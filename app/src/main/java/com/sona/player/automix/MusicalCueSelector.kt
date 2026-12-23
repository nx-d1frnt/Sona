package com.sona.player.automix

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Conservative local cue selection: unknown vocals are never treated as silence. */
internal object MusicalCueSelector {
    fun vocalRisk(track: TrackAnalysis, startMs: Long, endMs: Long): Float? {
        if (!track.hasCurrentVocalAnalysis) return null
        if (endMs <= startMs) return null
        val relevant = track.vocalSections.filter { it.startMs < endMs && it.endMs > startMs && it.score.isFinite() }
        val boundaries = (listOf(startMs, endMs) + relevant.flatMap {
            listOf(it.startMs.coerceAtLeast(startMs), it.endMs.coerceAtMost(endMs))
        }).distinct().sorted()
        var covered = 0L
        var weighted = 0.0
        for ((start, end) in boundaries.zipWithNext()) {
            val score = relevant.filter { it.startMs <= start && it.endMs >= end }.maxOfOrNull { it.score }
            if (score != null) {
                covered += end - start
                weighted += (end - start) * score.toDouble()
            }
        }
        return if (covered >= (endMs - startMs) * 0.85) (weighted / covered).toFloat() else null
    }

    fun isVocalPause(track: TrackAnalysis, cue: Long): Boolean =
        (vocalRisk(track, cue, cue + 1000L) ?: 1f) < 0.25f &&
            (vocalRisk(track, cue, cue + 3000L) ?: 1f) < 0.35f

    fun beatSection(track: TrackAnalysis, positionMs: Long): BeatSection? = track.beatSections
        .filter { it.confidence >= 0.65f && positionMs in it.startMs..it.endMs && it.bpm.isFinite() && it.bpm > 0 }
        .maxByOrNull { it.confidence }

    fun outgoing(track: TrackAnalysis, baseMs: Long, overlapMs: Long, early: Boolean, avoidVocalClash: Boolean = true): Long {
        val minimum = if (early) max(90_000L, (track.durationMs * 0.52).toLong())
            else (track.durationMs * 0.70).toLong()
        val lower = max(minimum, baseMs - 1500L)
        val upper = min(baseMs + 4000L, track.durationMs - overlapMs - 500L)
        return choose(track, baseMs, lower, upper, overlapMs, outgoing = true, avoidVocalClash = avoidVocalClash)
    }

    fun incoming(
        track: TrackAnalysis,
        baseMs: Long,
        overlapMs: Long,
        avoidVocalClash: Boolean = true,
        maxIntroSkipMs: Long = 24_000L
    ): Long {
        if (maxIntroSkipMs <= 0L) return 0L
        val cappedBase = baseMs.coerceAtMost(maxIntroSkipMs)
        return choose(track, cappedBase, (cappedBase - 1500L).coerceAtLeast(0L),
            minOf(cappedBase + 5000L, maxIntroSkipMs, track.durationMs - overlapMs - 1000L), overlapMs, outgoing = false, avoidVocalClash = avoidVocalClash)
    }

    /** Shared entry bound: an outro decision must never turn into skipping half the next song. */
    fun maxEntryCue(
        track: TrackAnalysis,
        overlap: Long,
        maxIntroSkipMs: Long = 24_000L,
        minPlayedMs: Long = TrackListeningGuard.MIN_PLAYED_MS
    ): Long = minOf(maxIntroSkipMs.coerceAtLeast(0L),
        (track.durationMs * 0.12).toLong(), track.durationMs - overlap - 1000L,
        track.mixOutMs - minPlayedMs).coerceAtLeast(0L)

    /** Score only intro entries; middle exit selection is independent of incoming entry. */
    fun djIncoming(
        track: TrackAnalysis,
        base: Long,
        overlap: Long,
        outgoingVoice: Float,
        maxIntroSkipMs: Long = 24_000L,
        minPlayedMs: Long = TrackListeningGuard.MIN_PLAYED_MS
    ): Long {
        val upper = maxEntryCue(track, overlap, maxIntroSkipMs, minPlayedMs)
        if (upper <= 0L) return 0L
        val target = base.coerceIn(0L, upper)
        val beats = track.beatSections.filter { it.confidence >= 0.45f }
            .flatMap { section -> section.beatsMs.filter { it in section.startMs..section.endMs } }.toSet()
        val measured = track.vocalSections.flatMap { section ->
            (section.startMs..section.endMs step 1000L).toList()
        }
        val candidates = (measured + beats + base + track.deepCueInMs).distinct().filter { it in 0L..upper }
        return candidates.minByOrNull { cue ->
            val risk = vocalRisk(track, cue, cue + 3000L) ?: 1f
            val distance = abs(cue - target).toFloat() / track.durationMs.coerceAtLeast(1L)
            risk * outgoingVoice * 0.5f + distance * 1.2f - if (cue in beats) 0.06f else 0f
        } ?: target
    }

    private fun choose(track: TrackAnalysis, baseMs: Long, lower: Long, upper: Long,
                       overlapMs: Long, outgoing: Boolean, avoidVocalClash: Boolean): Long {
        if (upper < lower || track.vocalSections.isEmpty() && track.beatSections.isEmpty()) return baseMs
        val confidentSections = track.beatSections.filter { it.confidence >= 0.65f }
        val beats = confidentSections.flatMap { it.beatsMs }.filter { it in lower..upper }.toSet()
        val downbeats = confidentSections.flatMap { it.downbeatsMs }.filter { it in lower..upper }.toSet()
        val candidates = ((lower..upper step 500L).toList() + beats + baseMs).filter { it in lower..upper }
        return candidates.minByOrNull { cue ->
            val end = cue + (overlapMs * if (outgoing) 1.0 else 0.75).toLong()
            val risk = if (avoidVocalClash) vocalRisk(track, cue, end) ?: 0.5f else 0f
            val beatBonus = if (cue in beats) {
                0.10f + if (risk < 0.25f && cue in downbeats) 0.04f else 0f
            } else 0f
            // Preserve context: moving several seconds requires a meaningful reduction in vocal activity.
            risk + abs(cue - baseMs) / 5000f * 0.15f - beatBonus
        } ?: baseMs
    }

    fun tempoRatios(from: TrackAnalysis, to: TrackAnalysis, mode: AutomixMode): Pair<Float, Float> {
        val outPosition = from.effectiveMixOutMs(mode, to)
        val inPosition = to.effectiveCueInMs(mode, from.energy, from)
        return tempoRatiosAt(from, to, outPosition, inPosition)
    }

    fun tempoRatiosAt(
        from: TrackAnalysis,
        to: TrackAnalysis,
        outPosition: Long,
        inPosition: Long,
        maxShiftFraction: Float = 0.06f
    ): Pair<Float, Float> {
        if (maxShiftFraction <= 0f) return 1f to 1f
        val outBeat = beatSection(from, outPosition) ?: return 1f to 1f
        val inBeat = beatSection(to, inPosition) ?: return 1f to 1f
        val ratios = AutomixQueueSelector.computeTempoSyncRatios(outBeat.bpm, inBeat.bpm, maxShiftFraction)
        val a = outBeat.bpm * ratios.first
        val b = inBeat.bpm * ratios.second
        val relativeDiff = minOf(abs(a - b), abs(a - b * 2), abs(a - b * 0.5f)) / a
        return if (relativeDiff <= 0.01f) ratios else 1f to 1f
    }

    private fun beatSectionForTiming(track: TrackAnalysis, positionMs: Long, minConfidence: Float = 0.45f): BeatSection? =
        track.beatSections
            .filter { it.confidence >= minConfidence && positionMs in it.startMs..it.endMs && it.bpm.isFinite() && it.bpm > 0 }
            .maxByOrNull { it.confidence }

    fun isMeasuredBeat(track: TrackAnalysis, positionMs: Long): Boolean =
        beatSectionForTiming(track, positionMs)?.beatsMs?.any { abs(it - positionMs) <= 60L } == true

    fun isDownbeat(track: TrackAnalysis, positionMs: Long): Boolean =
        beatSectionForTiming(track, positionMs)?.downbeatsMs?.any { abs(it - positionMs) <= 60L } == true

    fun nextBeatForStart(
        track: TrackAnalysis,
        positionMs: Long,
        notBeforeMs: Long,
        preferDownbeat: Boolean = false
    ): Long? {
        val section = beatSectionForTiming(track, positionMs) ?: return null
        if (preferDownbeat) {
            section.downbeatsMs.firstOrNull { it >= notBeforeMs && it <= positionMs + 2200L }?.let { return it }
        }
        return section.beatsMs.firstOrNull { it >= notBeforeMs && it <= positionMs + 1500L }
    }
}

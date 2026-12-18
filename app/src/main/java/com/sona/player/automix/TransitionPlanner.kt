package com.sona.player.automix

import kotlin.math.*

internal data class TransitionPlan(
    val tool: AutomixTransitionTool,
    val mixOutMs: Long,
    val cueInMs: Long,
    val durationMs: Long,
    val outgoingTempoRatio: Float = 1f,
    val incomingTempoRatio: Float = 1f,
    val echoDelayMs: Float = 320f,
    val handoffFraction: Float = 0.5f,
    val outgoingGain: Float = 1f,
    val incomingGain: Float = 1f,
    val quality: TransitionQuality? = null,
    val vocalDuckingActive: Boolean = false
)

/** One decision for queue previews and playback, including optional manual-skip position. */
internal object TransitionPlanner {
    private data class Key(val fromId: Long, val toId: Long, val mode: AutomixMode, val entryPositionMs: Long, val preferences: AutomixPreferences)
    private data class Cached(val from: TrackAnalysis, val to: TrackAnalysis, val plan: TransitionPlan)
    private val previews = java.util.LinkedHashMap<Key, Cached>(64, 0.75f, true)

    fun plan(from: TrackAnalysis, to: TrackAnalysis, mode: AutomixMode,
             customDurationMs: Long? = null, actualOutPositionMs: Long? = null, entryPositionMs: Long = 0L,
             preferences: AutomixPreferences = AutomixPreferences()): TransitionPlan {
        if (customDurationMs != null || actualOutPositionMs != null) {
            return computePlan(from, to, mode, customDurationMs, actualOutPositionMs, entryPositionMs, preferences)
        }
        val key = Key(from.songId, to.songId, mode, entryPositionMs, preferences)
        synchronized(previews) {
            previews[key]?.takeIf { it.from === from && it.to === to }?.let { return it.plan }
        }
        val result = computePlan(from, to, mode, entryPositionMs = entryPositionMs, preferences = preferences)
        synchronized(previews) {
            previews[key] = Cached(from, to, result)
            if (previews.size > 1024) previews.remove(previews.keys.first())
        }
        return result
    }

    private fun computePlan(from: TrackAnalysis, to: TrackAnalysis, mode: AutomixMode,
             customDurationMs: Long? = null, actualOutPositionMs: Long? = null, entryPositionMs: Long = 0L,
             preferences: AutomixPreferences = AutomixPreferences()): TransitionPlan {
        val planningMode = if (mode == AutomixMode.AUTO_DJ &&
            (from.autoMidCue() ?: Long.MAX_VALUE) < entryPositionMs + TrackListeningGuard.MIN_PLAYED_MS
        ) AutomixMode.CLASSIC_OUTRO else mode
        val resolved = from.resolveEffectiveMode(planningMode, to)
        val baseDuration = customDurationMs?.coerceIn(800L, 13_000L)
            ?: preferences.transitionDurationMs?.coerceIn(4000L, 16_000L)
            ?: if (resolved == AutomixMode.QUICK_MID_MIX) 8500L else from.crossfadeDurationMs.coerceIn(8500L, 13_000L)
        val defaultOut = actualOutPositionMs ?: from.effectiveMixOutMs(planningMode, to, baseDuration, preferences.avoidVocalClash)
        val baseOut = if (actualOutPositionMs != null) defaultOut else if (preferences.avoidVocalClash) pairMixOut(from, to, planningMode, defaultOut, baseDuration) else defaultOut
        val baseIn = to.effectiveCueInMs(planningMode, from.energy, from, baseDuration, preferences.avoidVocalClash)
        val rawOut = actualOutPositionMs ?: if (resolved == AutomixMode.QUICK_MID_MIX) baseOut else from.mixOutMs
        val outBeat = rhythmSection(from, baseOut)
        val inBeat = rhythmSection(to, baseIn)
        val bpm = outBeat?.bpm
        val period = if (bpm != null) 60_000f / bpm else null
        val gap = if (outBeat != null && inBeat != null) {
            minOf(abs(outBeat.bpm - inBeat.bpm), abs(outBeat.bpm - inBeat.bpm * 2),
                abs(outBeat.bpm - inBeat.bpm * 0.5f)) / outBeat.bpm
        } else null
        val ratios = MusicalCueSelector.tempoRatiosAt(from, to, baseOut, baseIn)
        var tool = if (outBeat == null || inBeat == null) AutomixTransitionTool.SILKY_WARM_ISOLATOR
            else AutomixQueueSelector.selectOptimalTransitionTool(from, to, baseOut, baseIn, preferences)
        var out = baseOut
        var cue = baseIn
        var duration = baseDuration
        var handoff = 0.5f

        // Whole-track handoff: preserve the outgoing vocal while a measured instrumental intro enters.
        val outgoingVoice = MusicalCueSelector.vocalRisk(from, rawOut, rawOut + 1000L)
        if (preferences.avoidVocalClash && outgoingVoice != null && outgoingVoice >= 0.35f && (gap == null || gap <= 0.12f)) {
            val voiceEnd = (rawOut + 1000L..rawOut + 6000L step 250L).firstOrNull {
                (MusicalCueSelector.vocalRisk(from, it, it + 1000L) ?: 1f) < 0.20f
            }
            if (voiceEnd != null) {
                val introLeadMs = ((voiceEnd - rawOut + 750L) * ratios.second / ratios.first).toLong()
                val instrumentalCue = (to.vocalSections.flatMap { (it.startMs..it.endMs step 500L).toList() } + baseIn)
                    .filter { it >= 0 && it <= to.durationMs - baseDuration &&
                        it <= MusicalCueSelector.maxEntryCue(to, baseDuration) &&
                        (MusicalCueSelector.vocalRisk(to, it, it + introLeadMs) ?: 1f) < 0.20f }
                    .minByOrNull { abs(it - baseIn) }
                if (instrumentalCue != null && rawOut >= 0 && rawOut + baseDuration < from.durationMs) {
                    val snappedCue = nearestBeat(to, instrumentalCue)
                        ?.takeIf {
                            it <= MusicalCueSelector.maxEntryCue(to, baseDuration) &&
                                (MusicalCueSelector.vocalRisk(to, it, it + introLeadMs) ?: 1f) < 0.20f
                        } ?: instrumentalCue
                    tool = AutomixTransitionTool.VOCAL_HANDOFF
                    out = rawOut
                    cue = snappedCue
                    handoff = ((voiceEnd - rawOut).toFloat() / ratios.first / baseDuration).coerceIn(0.15f, 0.70f)
                }
            }
        }
        if (tool == AutomixTransitionTool.VINYL_BRAKE) {
            duration = ((period ?: 500f) * 6).toLong().coerceIn(3500L, 5000L)
            handoff = 0.62f
            cue = nearestBeat(to, baseIn)?.takeIf { it <= MusicalCueSelector.maxEntryCue(to, duration) } ?: baseIn
            out = if (actualOutPositionMs == null) nearestBeat(from, baseOut)?.takeIf {
                mode != AutomixMode.AUTO_DJ || resolved != AutomixMode.QUICK_MID_MIX ||
                    MusicalCueSelector.isVocalPause(from, it)
            } ?: baseOut else baseOut
        } else if (tool != AutomixTransitionTool.VOCAL_HANDOFF) {
            val outVoice = MusicalCueSelector.vocalRisk(from, baseOut, baseOut + 2000L)
            val inVoice = MusicalCueSelector.vocalRisk(to, baseIn, baseIn + 2000L)
            // Only fall back to a short 1-2s BEAT_CUT when BPMs are genuinely incompatible (> 10% gap)
            // OR when local beat confidence is too weak (< 0.65f) to tempo-sync across a sharp energy drop.
            // Never overwrite HIGH_PASS_RISER_SLAM, BASS_SWAP_DROP, or HALF_DOUBLE_TIME_BRIDGE when
            // both decks have confident beat grids (>= 0.65f) and can lock tempos cleanly!
            val canTempoSync = outBeat != null && inBeat != null &&
                outBeat.confidence >= 0.65f && inBeat.confidence >= 0.65f && (gap ?: 1f) <= 0.10f
            if (outBeat != null && inBeat != null && !canTempoSync &&
                (gap!! > 0.10f || abs(from.energy - to.energy) >= 0.18f) && outVoice != null && outVoice < 0.35f &&
                inVoice != null && inVoice < 0.35f) {
                tool = AutomixTransitionTool.BEAT_CUT
                duration = ((period ?: 500f) * 2).toLong().coerceIn(1000L, 2000L)
                cue = nearestBeat(to, baseIn)?.takeIf { it <= MusicalCueSelector.maxEntryCue(to, duration) } ?: baseIn
                out = if (actualOutPositionMs == null) nearestBeat(from, baseOut)?.takeIf {
                    mode != AutomixMode.AUTO_DJ || resolved != AutomixMode.QUICK_MID_MIX ||
                        MusicalCueSelector.isVocalPause(from, it)
                } ?: baseOut else baseOut
            } else if ((period != null && gap != null && gap > 0.10f) ||
                    (preferences.avoidVocalClash && outVoice != null && outVoice > 0.35f && inVoice != null && inVoice > 0.35f)) {
                tool = AutomixTransitionTool.ECHO_OUT
                duration = ((period ?: 500f) * 6).toLong().coerceIn(2500L, 4500L)
            }
        }
        // Echo Out and Vinyl Brake bridge grooves at natural speed. No Sonic parameter drain may synthesize
        // an EOF tail before the real media item ends.
        cue = cue.coerceIn(0L, MusicalCueSelector.maxEntryCue(to, duration))
        val finalRatios = if (tool == AutomixTransitionTool.ECHO_OUT || tool == AutomixTransitionTool.VINYL_BRAKE) 1f to 1f
            else MusicalCueSelector.tempoRatiosAt(from, to, out, cue)
        if (customDurationMs == null && outBeat != null && inBeat != null &&
            tool !in setOf(AutomixTransitionTool.ECHO_OUT, AutomixTransitionTool.VINYL_BRAKE, AutomixTransitionTool.BEAT_CUT)
        ) {
            val maxAvail = minOf(
                ((from.durationMs - out) / finalRatios.first).toLong(),
                ((to.durationMs - cue) / finalRatios.second).toLong()
            ).coerceAtLeast(800L)
            duration = quantizeToEvenBars(duration, outBeat.bpm * finalRatios.first, 4000L, minOf(16_000L, maxAvail))
                .coerceIn(800L, maxAvail)
        }
        val outVoiceRisk = MusicalCueSelector.vocalRisk(from, out, out + (duration * finalRatios.first).toLong())
        val inVoiceRisk = MusicalCueSelector.vocalRisk(to, cue, cue + (duration * finalRatios.second).toLong())
        val vocalDuckingActive = preferences.avoidVocalClash && (outVoiceRisk != null && outVoiceRisk >= 0.28f) &&
            (inVoiceRisk != null && inVoiceRisk >= 0.28f)
        val plan = TransitionPlan(tool, out, cue, duration,
            finalRatios.first, finalRatios.second,
            echoDelayMs = if (period != null) period * if (from.energy >= 0.8f) 0.5f else 1f else 320f,
            handoffFraction = handoff,
            outgoingGain = LoudnessNormalizer.transitionGain(from, out), incomingGain = LoudnessNormalizer.transitionGain(to, cue),
            vocalDuckingActive = vocalDuckingActive)
        return choosePlan(from, to, plan, preferences, customDurationMs != null)
    }

    /** Bounded alternatives; preserve rule-based musical intent unless another plan is clearly better. */
    private fun choosePlan(from: TrackAnalysis, to: TrackAnalysis, baseline: TransitionPlan,
                           preferences: AutomixPreferences, manual: Boolean): TransitionPlan {
        fun rated(plan: TransitionPlan): TransitionPlan {
            val outVoice = MusicalCueSelector.vocalRisk(from, plan.mixOutMs,
                plan.mixOutMs + (plan.durationMs * plan.outgoingTempoRatio).toLong())
            val inVoice = MusicalCueSelector.vocalRisk(to, plan.cueInMs,
                plan.cueInMs + (plan.durationMs * plan.incomingTempoRatio).toLong())
            return plan.copy(vocalDuckingActive = preferences.avoidVocalClash &&
                outVoice != null && inVoice != null && outVoice >= 0.28f && inVoice >= 0.28f,
                quality = TransitionQualityEvaluator.evaluate(from, to, plan))
        }
        val original = rated(baseline)
        // A handoff's instrumental lead must last until the outgoing vocal finishes.
        if (baseline.tool == AutomixTransitionTool.VOCAL_HANDOFF) return original
        val candidates = mutableListOf(original)
        val allowNaturalFallback = (baseline.outgoingTempoRatio == 1f && baseline.incomingTempoRatio == 1f) ||
            (from.durationMs - baseline.mixOutMs < baseline.durationMs) ||
            original.vocalDuckingActive
        if (allowNaturalFallback) {
            val shortDuration = minOf(baseline.durationMs, 4000L,
                from.durationMs - baseline.mixOutMs, to.durationMs - baseline.cueInMs).coerceAtLeast(800L)
            val natural = baseline.copy(tool = AutomixTransitionTool.SILKY_WARM_ISOLATOR,
                durationMs = shortDuration, outgoingTempoRatio = 1f, incomingTempoRatio = 1f,
                handoffFraction = 0.5f)
            candidates += rated(natural)
        }
        if (!manual && baseline.durationMs > 4000L) {
            candidates += rated(baseline.copy(durationMs = maxOf(4000L, baseline.durationMs * 2 / 3)))
        }
        // Test nearby measured intro entries and the cleanest vocal-free beat without moving the outgoing exit.
        if (preferences.avoidVocalClash) {
            val maxCue = MusicalCueSelector.maxEntryCue(to, baseline.durationMs)
            val nearbyCues = listOf(-1000L, 1000L).mapNotNull { offset ->
                val cue = baseline.cueInMs + offset
                if (cue in 0L..maxCue && rhythmSection(to, cue) != null) nearestBeat(to, cue)?.takeIf { it <= maxCue } else null
            }
            val cleanBeat = to.beatSections.filter { it.confidence >= 0.45f }
                .flatMap { it.beatsMs }
                .filter { it in 0L..maxCue }
                .minByOrNull { cue -> MusicalCueSelector.vocalRisk(to, cue, cue + baseline.durationMs / 2) ?: 1f }
            for (snapped in (nearbyCues + listOfNotNull(cleanBeat)).distinct()) {
                val ratios = if (baseline.tool in listOf(AutomixTransitionTool.ECHO_OUT, AutomixTransitionTool.VINYL_BRAKE))
                    1f to 1f else MusicalCueSelector.tempoRatiosAt(from, to, baseline.mixOutMs, snapped)
                candidates += rated(baseline.copy(cueInMs = snapped, outgoingTempoRatio = ratios.first,
                    incomingTempoRatio = ratios.second, incomingGain = LoudnessNormalizer.transitionGain(to, snapped)))
            }
        }
        fun utility(plan: TransitionPlan): Float {
            val quality = TransitionQualityEvaluator.evaluate(from, to, plan, preferences)
            return quality.scorePercent * (0.65f + quality.confidencePercent * 0.0035f)
        }
        val scored = candidates.map { it to utility(it) }
        val best = scored.maxByOrNull { it.second }!!
        return if (best.second > scored.first().second + 6f) best.first else original
    }

    /** Re-evaluate the outgoing window for this particular incoming vocal, not just the song alone. */
    private fun pairMixOut(from: TrackAnalysis, to: TrackAnalysis, mode: AutomixMode,
                           base: Long, overlap: Long): Long {
        val cue = to.effectiveCueInMs(mode, from.energy, from, overlap)
        val incomingVoice = MusicalCueSelector.vocalRisk(to, cue, cue + 3000L) ?: return base
        if (incomingVoice < 0.35f) return base // Leave room for vocal handoff into an instrumental intro.
        val early = from.resolveEffectiveMode(mode, to) == AutomixMode.QUICK_MID_MIX
        val lower = maxOf(base - 6000L, if (early) maxOf(90_000L, (from.durationMs * 0.55).toLong())
            else (from.durationMs * 0.70).toLong())
        val upper = minOf(base + 6000L, from.durationMs - overlap - 500L,
            if (early) (from.durationMs * 0.67).toLong() else from.durationMs)
        if (upper < lower) return base
        fun score(position: Long): Float {
            val voice = MusicalCueSelector.vocalRisk(from, position, position + 3000L) ?: return Float.POSITIVE_INFINITY
            return voice * incomingVoice + abs(position - base) / 6000f * 0.12f
        }
        val candidates = ((lower..upper step 500L).toList() + base).filter {
            !early || mode != AutomixMode.AUTO_DJ || MusicalCueSelector.isVocalPause(from, it)
        }
        val best = candidates.minByOrNull { score(it) } ?: base
        return if (score(best) < score(base)) best else base
    }

    private fun quantizeToEvenBars(targetMs: Long, syncedBpm: Float, minMs: Long, maxMs: Long): Long {
        if (!syncedBpm.isFinite() || syncedBpm <= 0f || maxMs < minMs) return targetMs
        val twoBarsMs = (60_000f / syncedBpm) * 8f
        val pairs = (targetMs / twoBarsMs).roundToInt().coerceAtLeast(1)
        return (pairs * twoBarsMs).roundToLong().coerceIn(minMs, maxMs)
    }

    // Style selection tolerates moderate rhythm evidence; tempo stretching still uses
    // MusicalCueSelector's stricter 0.65 threshold and residual-tempo check.
    private fun rhythmSection(track: TrackAnalysis, position: Long): BeatSection? = track.beatSections
        .filter { it.confidence >= 0.45f && it.bpm.isFinite() && it.bpm > 0 &&
            position in it.startMs..it.endMs && it.beatsMs.size >= 6 }
        .maxByOrNull { it.confidence }

    private fun nearestBeat(track: TrackAnalysis, position: Long): Long? {
        val section = rhythmSection(track, position) ?: return null
        val candidates = section.beatsMs.filter { it >= position && it <= position + 750L }
        if (candidates.isEmpty()) return null
        val phrases = section.phraseBoundaries16Ms.toSet()
        val downbeats = section.downbeatsMs.toSet()
        return candidates.minByOrNull { b ->
            val priority = when {
                b in phrases -> 0
                b in downbeats -> 1
                else -> 2
            }
            priority * 10_000L + abs(b - position)
        }
    }
}

/** Pure gain envelopes, shared with the audio-engine regression tests. */
internal object TransitionEnvelopes {
    fun gains(tool: AutomixTransitionTool, progress: Float, handoff: Float = 0.5f): Pair<Float, Float> {
        val t = progress.coerceIn(0f, 1f)
        val angle = PI * 0.5
        return when (tool) {
            AutomixTransitionTool.VOCAL_HANDOFF -> {
                val boundary = handoff.coerceIn(0.15f, 0.7f)
                val exit = ((t - boundary) / 0.22f).coerceIn(0f, 1f)
                val incoming = if (t < boundary) 0.12f * (t / boundary)
                    else 0.12f + 0.88f * sin(((t - boundary) / (1 - boundary)) * angle).toFloat()
                cos(exit * angle).toFloat().coerceAtLeast(0f) to incoming
            }
            AutomixTransitionTool.ECHO_OUT -> 1f to sin(t * angle).toFloat() // dry/wet exit is inside DSP
            AutomixTransitionTool.BEAT_CUT, AutomixTransitionTool.SILKY_WARM_ISOLATOR ->
                cos(t * angle).toFloat().coerceAtLeast(0f) to sin(t * angle).toFloat()
            AutomixTransitionTool.VINYL_BRAKE -> {
                val out = if (t < 0.62f) {
                    1f - (t / 0.62f) * 0.12f
                } else {
                    val brakeFrac = ((t - 0.62f) / 0.38f).coerceIn(0f, 1f)
                    0.88f * (1f - brakeFrac).pow(2)
                }
                val incoming = if (t < 0.60f) {
                    (t / 0.60f) * 0.45f
                } else {
                    0.45f + ((t - 0.60f) / 0.40f) * 0.55f
                }
                out.coerceAtLeast(0f) to incoming.coerceIn(0f, 1f)
            }
            AutomixTransitionTool.HIGH_PASS_RISER_SLAM -> {
                val out = if (t < 0.48f) 1f - t / 0.48f * 0.15f else {
                    val tail = ((t - 0.48f) / 0.52f).coerceIn(0f, 1f)
                    0.85f * (1 - tail).pow(2)
                }
                val incoming = when {
                    t < 0.45f -> t / 0.45f * 0.72f
                    t < 0.52f -> 0.72f + (t - 0.45f) / 0.07f * 0.28f
                    else -> 1f
                }
                out to incoming
            }
            else -> {
                val out = if (t < 0.45f) 1f - t / 0.45f * 0.12f else
                    0.88f * cos(((t - 0.45f) / 0.55f).coerceIn(0f, 1f) * angle).toFloat()
                val incoming = when {
                    t < 0.44f -> sin(t / 0.44f * angle).toFloat() * 0.84f
                    t < 0.54f -> 0.84f + (t - 0.44f) / 0.10f * 0.16f
                    else -> 1f
                }
                out.coerceAtLeast(0f) to incoming
            }
        }
    }
}

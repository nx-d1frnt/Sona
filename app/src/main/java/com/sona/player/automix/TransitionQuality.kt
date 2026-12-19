package com.sona.player.automix

import kotlin.math.abs
import kotlin.math.roundToInt

/** Heuristic prediction, not a listening rating. Confidence describes local analysis coverage. */
data class TransitionQuality(val scorePercent: Int, val confidencePercent: Int)

internal object TransitionQualityEvaluator {
    fun evaluate(from: TrackAnalysis, to: TrackAnalysis, plan: TransitionPlan,
                 preferences: AutomixPreferences = AutomixPreferences()): TransitionQuality {
        if (plan.durationMs <= 0 || plan.mixOutMs < 0 || plan.cueInMs < 0 ||
            plan.mixOutMs >= from.durationMs || plan.cueInMs >= to.durationMs ||
            !plan.outgoingTempoRatio.isFinite() || plan.outgoingTempoRatio <= 0 ||
            !plan.incomingTempoRatio.isFinite() || plan.incomingTempoRatio <= 0) {
            return TransitionQuality(0, 0)
        }
        val outBpm = AutomixQueueSelector.localBpm(from, plan.mixOutMs) * plan.outgoingTempoRatio
        val inBpm = AutomixQueueSelector.localBpm(to, plan.cueInMs) * plan.incomingTempoRatio
        val validTempo = outBpm.isFinite() && inBpm.isFinite() && outBpm > 0 && inBpm > 0
        val gap = if (validTempo) minOf(abs(outBpm - inBpm), abs(outBpm - inBpm * 2),
            abs(outBpm - inBpm * 0.5f)) / outBpm else 1f
        // Short cuts and echo tails can bridge different grooves; sustained blends need tempo lock.
        val tempoTolerance = when (plan.tool) {
            AutomixTransitionTool.BEAT_CUT, AutomixTransitionTool.ECHO_OUT,
            AutomixTransitionTool.VINYL_BRAKE, AutomixTransitionTool.DOWNBEAT_DROP_CUT -> 0.40f
            else -> 0.12f
        }
        val tempo = if (validTempo) (1f - gap / tempoTolerance).coerceIn(0f, 1f) else 0.3f
        var conflict = 0f
        var knownVocals = 0
        val samples = 12
        for (i in 0 until samples) {
            val elapsed = plan.durationMs * i / samples
            val window = (plan.durationMs / samples).coerceAtLeast(1L)
            val outStart = plan.mixOutMs + (elapsed * plan.outgoingTempoRatio).toLong()
            val inStart = plan.cueInMs + (elapsed * plan.incomingTempoRatio).toLong()
            val outVoice = MusicalCueSelector.vocalRisk(from, outStart,
                outStart + (window * plan.outgoingTempoRatio).toLong().coerceAtLeast(1L))
            val inVoice = MusicalCueSelector.vocalRisk(to, inStart,
                inStart + (window * plan.incomingTempoRatio).toLong().coerceAtLeast(1L))
            if (outVoice != null && inVoice != null) knownVocals++
            var (outGain, inGain) = TransitionEnvelopes.gains(plan.tool, i.toFloat() / samples, plan.handoffFraction)
            // Echo and downbeat cut match the DSP dry/echo decay curves instead of feeding fresh vocals.
            val progress = i.toFloat() / samples
            if (plan.tool == AutomixTransitionTool.ECHO_OUT) {
                val dry = (1f - progress / 0.40f).coerceIn(0f, 1f)
                val echo = when {
                    progress < 0.20f -> progress / 0.20f * 0.60f
                    progress < 0.55f -> 0.60f
                    else -> 0.60f * ((1f - progress) / 0.45f).coerceIn(0f, 1f).let { it * it }
                }
                outGain *= (dry + echo).coerceAtMost(1f)
            } else if (plan.tool == AutomixTransitionTool.DOWNBEAT_DROP_CUT) {
                val dry = if (progress < 0.35f) 1f else (1f - (progress - 0.35f) / 0.17f).coerceIn(0f, 1f)
                val echo = when {
                    progress < 0.25f -> 0f
                    progress < 0.55f -> 0.50f
                    else -> 0.50f * ((1f - progress) / 0.45f).coerceIn(0f, 1f).let { it * it }
                }
                outGain *= (dry + echo).coerceAtMost(1f)
            }
            var sampleConflict = (outVoice ?: 0.5f) * (inVoice ?: 0.5f) * minOf(outGain, inGain)
            if (plan.vocalDuckingActive && plan.tool != AutomixTransitionTool.ECHO_OUT &&
                plan.tool != AutomixTransitionTool.DOWNBEAT_DROP_CUT) {
                sampleConflict *= 0.85f
            }
            conflict += sampleConflict
        }
        val vocalSafety = (1f - 2f * conflict / samples).coerceIn(0f, 1f)
        fun beatConfidence(track: TrackAnalysis, position: Long) = track.beatSections
            .filter { position in it.startMs..it.endMs && it.bpm.isFinite() && it.bpm > 0 && it.beatsMs.size >= 6 }
            .maxOfOrNull { it.confidence.coerceIn(0f, 1f) } ?: 0f
        val rhythm = minOf(beatConfidence(from, plan.mixOutMs), beatConfidence(to, plan.cueInMs))
        val keyA = from.musicalKey
        val keyB = to.musicalKey
        val keyConfidence = if (keyA != null && keyB != null) minOf(keyA.confidence, keyB.confidence) else 0f
        val harmony = if (keyA != null && keyB != null) MusicalKey.compatibility(keyA, keyB) else 0.5f
        val isShortBridge = plan.tool in setOf(
            AutomixTransitionTool.BEAT_CUT, AutomixTransitionTool.ECHO_OUT,
            AutomixTransitionTool.VINYL_BRAKE, AutomixTransitionTool.DOWNBEAT_DROP_CUT
        )
        val effectiveHarmony = if (isShortBridge && harmony < 0.45f) harmony + (1f - harmony) * 0.55f else harmony
        val outEnergy = LoudnessNormalizer.localEnergy(from, plan.mixOutMs)
        val inEnergy = LoudnessNormalizer.localEnergy(to, plan.cueInMs)
        val energyDelta = inEnergy - outEnergy
        val energy = (1f - abs(energyDelta)).coerceIn(0f, 1f)
        val toolFit = if (preferences.energyMatching) {
            when (plan.tool) {
                AutomixTransitionTool.HIGH_PASS_RISER_SLAM, AutomixTransitionTool.BEAT_ROLL_DROP -> when {
                    energyDelta >= 0.10f -> 0.05f
                    energyDelta <= -0.15f -> -0.05f
                    else -> 0f
                }
                AutomixTransitionTool.VINYL_BRAKE, AutomixTransitionTool.FILTER_ECHO_WASH -> when {
                    energyDelta <= -0.10f -> 0.05f
                    energyDelta >= 0.15f -> -0.04f
                    else -> 0f
                }
                else -> 0f
            }
        } else 0f
        val availableOut = (from.durationMs - plan.mixOutMs) / plan.outgoingTempoRatio
        val availableIn = (to.durationMs - plan.cueInMs) / plan.incomingTempoRatio
        val coverage = (minOf(availableOut, availableIn) / plan.durationMs).coerceIn(0f, 1f)
        val vocalWeight = if (preferences.avoidVocalClash) 0.35f else 0f
        val energyWeight = if (preferences.energyMatching) 0.15f else 0f
        val harmonyWeight = if (preferences.harmonicMixingStrict) 0.15f else 0f
        val baseScore = (tempo * 0.35f + vocalSafety * vocalWeight + energy * energyWeight + effectiveHarmony * harmonyWeight) /
            (0.35f + vocalWeight + energyWeight + harmonyWeight) * coverage
        val score = (baseScore + toolFit).coerceIn(0f, 1f)
        val vocalConfidenceWeight = if (preferences.avoidVocalClash) 0.40f else 0f
        val keyConfidenceWeight = if (preferences.harmonicMixingStrict) 0.15f else 0f
        val confidence = (rhythm * 0.45f + knownVocals.toFloat() / samples * vocalConfidenceWeight +
            keyConfidence * keyConfidenceWeight) / (0.45f + vocalConfidenceWeight + keyConfidenceWeight)
        return TransitionQuality((score * 100).roundToInt().coerceIn(0, 100),
            (confidence * 100).roundToInt().coerceIn(0, 100))
    }
}

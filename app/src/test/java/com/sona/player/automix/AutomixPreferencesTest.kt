package com.sona.player.automix

import com.sona.player.data.repository.UserSettings
import org.junit.Assert.*
import org.junit.Test

class AutomixPreferencesTest {
    private fun track(id: Long) = TrackAnalysis(id, 120f, 0.7f, 0L, 285_000L, 11_000L, 300_000L,
        beatSections = listOf(BeatSection(0, 300_000, 120f, 0.95f, (0L..300_000L step 500L).toList())),
        vocalSections = listOf(VocalSection(0, 300_000, 0.05f)))

    @Test fun settingsMapToBoundedPlanningInputs() {
        val prefs = UserSettings(transitionDurationSeconds = 100, harmonicMixingStrict = false,
            avoidVocalClash = false, energyMatching = false).automixPreferences()
        assertEquals(16_000L, prefs.transitionDurationMs)
        assertFalse(prefs.harmonicMixingStrict)
        assertFalse(prefs.avoidVocalClash)
        assertFalse(prefs.energyMatching)
        assertEquals(4000L, UserSettings(transitionDurationSeconds = -1).automixPreferences().transitionDurationMs)
    }

    @Test fun durationSettingChangesPlanAndPreviewCache() {
        val a = track(1)
        val b = track(2)
        val short = AutomixPreferences(transitionDurationMs = 4000L)
        val long = short.copy(transitionDurationMs = 16_000L)
        val first = TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO, preferences = short)
        val second = TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO, preferences = long)
        assertEquals(4000L, first.durationMs)
        assertEquals(16_000L, second.durationMs)
        assertSame(first, TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO, preferences = short))
        assertNotSame(first, second)
        val saved = AutomixQueueSelector.buildSavedTransition(1, 2, a, b,
            AutomixMode.CLASSIC_OUTRO, preferences = long)
        assertEquals(second.durationMs, saved.overlapDurationMs)
        assertEquals(second.cueInMs, saved.cueInMs)
        assertEquals(second.quality, saved.quality)
    }

    @Test fun vocalToggleDisablesDuckingAndVocalDrivenEcho() {
        val a = track(1).copy(vocalSections = listOf(VocalSection(0, 300_000, 0.9f)))
        val b = track(2).copy(vocalSections = a.vocalSections)
        val enabled = TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO)
        val disabled = TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO,
            preferences = AutomixPreferences(avoidVocalClash = false))
        assertTrue(enabled.vocalDuckingActive)
        assertEquals(AutomixTransitionTool.ECHO_OUT, enabled.tool)
        assertFalse(disabled.vocalDuckingActive)
        assertNotEquals(AutomixTransitionTool.ECHO_OUT, disabled.tool)
    }

    @Test fun disablingEnergyAndHarmonyRemovesTheirRankingPenalty() {
        val a = track(1).copy(keyIndex = 0, keyConfidence = 1f)
        val same = track(2).copy(keyIndex = 0, keyConfidence = 1f)
        val different = same.copy(energy = 0.1f, keyIndex = 6)
        val unrestricted = AutomixPreferences(energyMatching = false, harmonicMixingStrict = false)
        assertTrue(AutomixQueueSelector.computeCompatibilityScore(a, same) >
            AutomixQueueSelector.computeCompatibilityScore(a, different))
        assertEquals(AutomixQueueSelector.computeCompatibilityScore(a, same, preferences = unrestricted),
            AutomixQueueSelector.computeCompatibilityScore(a, different, preferences = unrestricted), 0.0001f)
        val plan = TransitionPlan(AutomixTransitionTool.SILKY_WARM_ISOLATOR, 285_000L, 0L, 4000L)
        assertEquals(TransitionQualityEvaluator.evaluate(a, same, plan, unrestricted),
            TransitionQualityEvaluator.evaluate(a, different, plan, unrestricted))
    }

    @Test fun nearEofManualSkipChoosesShorterSafeFadeAndKeepsActualPosition() {
        val a = track(1)
        val b = track(2)
        val plan = TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO,
            customDurationMs = 11_000L, actualOutPositionMs = 297_000L)
        assertEquals(297_000L, plan.mixOutMs)
        assertEquals(AutomixTransitionTool.SILKY_WARM_ISOLATOR, plan.tool)
        assertTrue(plan.durationMs <= 3000L)
        assertTrue(plan.quality!!.scorePercent > 80)
    }

    @Test fun unknownLocalRhythmUsesConservativeFadeWithoutStretching() {
        val plan = TransitionPlanner.plan(track(1).copy(beatSections = emptyList()), track(2), AutomixMode.CLASSIC_OUTRO)
        assertEquals(AutomixTransitionTool.SILKY_WARM_ISOLATOR, plan.tool)
        assertEquals(1f, plan.outgoingTempoRatio, 0f)
        assertEquals(1f, plan.incomingTempoRatio, 0f)
    }
}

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
            preferences = AutomixPreferences(avoidVocalClash = false, vocalDuckingEnabled = false))
        val duckOnly = TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO,
            preferences = AutomixPreferences(avoidVocalClash = false, vocalDuckingEnabled = true))
        assertTrue(enabled.vocalDuckingActive)
        assertEquals(AutomixTransitionTool.ECHO_OUT, enabled.tool)
        assertFalse(disabled.vocalDuckingActive)
        assertNotEquals(AutomixTransitionTool.ECHO_OUT, disabled.tool)
        assertTrue(duckOnly.vocalDuckingActive)
        assertNotEquals(AutomixTransitionTool.ECHO_OUT, duckOnly.tool)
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

    @Test fun newAutomixPreferencesMapAndClampProperly() {
        val prefs = UserSettings(
            transitionStylePreset = TransitionStylePreset.SMOOTH,
            maxTempoShiftPercent = 99,
            quantizeTransitionsToBars = false,
            allowAutoMidMix = false,
            minAutoTransitionPlaySeconds = 5,
            maxIntroSkipSeconds = 99,
            avoidRepeatArtists = false,
            queueBalance = QueueBalance.VARIETY,
            timbreMatching = false,
            transitionLoudnessMatching = false,
            vocalDuckingEnabled = false,
            avoidRepeatedTransitionTools = false
        ).automixPreferences()
        assertEquals(TransitionStylePreset.SMOOTH, prefs.transitionStylePreset)
        assertEquals(6, prefs.maxTempoShiftPercent)
        assertFalse(prefs.quantizeTransitionsToBars)
        assertFalse(prefs.allowAutoMidMix)
        assertEquals(15, prefs.minAutoTransitionPlaySeconds)
        assertEquals(24, prefs.maxIntroSkipSeconds)
        assertFalse(prefs.avoidRepeatArtists)
        assertEquals(QueueBalance.VARIETY, prefs.queueBalance)
        assertFalse(prefs.timbreMatching)
        assertFalse(prefs.transitionLoudnessMatching)
        assertFalse(prefs.vocalDuckingEnabled)
        assertFalse(prefs.avoidRepeatedTransitionTools)
    }

    @Test fun smoothPresetAvoidsAggressiveTools() {
        val highEnergy = track(1).copy(energy = 0.85f)
        val chill = track(2).copy(
            bpm = 90f,
            energy = 0.30f,
            beatSections = listOf(BeatSection(0, 300_000, 90f, 0.95f, (0L..300_000L step 667L).toList()))
        )
        val tool = AutomixQueueSelector.selectOptimalTransitionTool(
            highEnergy, chill, preferences = AutomixPreferences(transitionStylePreset = TransitionStylePreset.SMOOTH)
        )
        assertNotEquals(AutomixTransitionTool.VINYL_BRAKE, tool)
        assertNotEquals(AutomixTransitionTool.HIGH_PASS_RISER_SLAM, tool)
    }

    @Test fun tempoSyncShiftLimitAndZeroDisableSync() {
        val (outOff, inOff) = AutomixQueueSelector.computeTempoSyncRatios(120f, 128f, maxShiftFraction = 0f)
        assertEquals(1f, outOff, 0f)
        assertEquals(1f, inOff, 0f)
        val (outLimited, inLimited) = AutomixQueueSelector.computeTempoSyncRatios(120f, 132f, maxShiftFraction = 0.03f)
        assertTrue(outLimited in 0.97f..1.03f)
        assertTrue(inLimited in 0.97f..1.03f)
    }

    @Test fun disablingQuantizeKeepsExactDurationAndZeroIntroSkipForcesZeroCue() {
        val a = track(1)
        val b = track(2).copy(cueInMs = 15_000L, deepCueInMs = 20_000L)
        val plan = TransitionPlanner.plan(
            a, b, AutomixMode.CLASSIC_OUTRO,
            preferences = AutomixPreferences(
                transitionDurationMs = 7_300L,
                quantizeTransitionsToBars = false,
                maxIntroSkipSeconds = 0
            )
        )
        assertEquals(7_300L, plan.durationMs)
        assertEquals(0L, plan.cueInMs)
    }

    @Test fun disablingAutoMidMixForcesOutro() {
        val a = track(1).copy(
            midMixOutMs = 175_000L,
            midMixConfidence = 0.95f,
            vocalSections = listOf(VocalSection(0, 300_000, 0.05f))
        )
        val b = track(2)
        val midAllowed = TransitionPlanner.plan(a, b, AutomixMode.AUTO_DJ, preferences = AutomixPreferences(allowAutoMidMix = true))
        val midBlocked = TransitionPlanner.plan(a, b, AutomixMode.AUTO_DJ, preferences = AutomixPreferences(allowAutoMidMix = false))
        assertTrue(midAllowed.mixOutMs < 210_000L)
        assertTrue(midBlocked.mixOutMs >= 210_000L)
    }
}

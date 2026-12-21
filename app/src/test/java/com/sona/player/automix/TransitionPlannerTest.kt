package com.sona.player.automix

import org.junit.Assert.*
import org.junit.Test

class TransitionPlannerTest {
    private fun beats(start: Long, end: Long, bpm: Float) = BeatSection(start, end, bpm, 0.95f,
        (start..end step (60_000 / bpm).toLong()).toList())
    private fun from() = TrackAnalysis(1, 120f, 0.7f, 0L, 285_000L, 11_000L, 300_000L,
        beatSections = listOf(beats(270_000, 300_000, 120f)),
        vocalSections = listOf(VocalSection(270_000, 300_000, 0.05f)))
    private fun to(bpm: Float = 120f) = TrackAnalysis(2, bpm, 0.7f, 0L, 285_000L, 11_000L, 300_000L,
        beatSections = listOf(beats(0, 24_000, bpm)), vocalSections = listOf(VocalSection(0, 24_000, 0.05f)))

    @Test fun vocalHandoffPreservesOutgoingPhraseAndFindsInstrumentalLead() {
        val outgoing = from().copy(vocalSections = listOf(
            VocalSection(270_000, 287_000, 0.9f), VocalSection(287_000, 300_000, 0.02f)))
        val incoming = to().copy(vocalSections = listOf(VocalSection(0, 4000, 0.01f), VocalSection(4000, 24_000, 0.9f)))
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ)
        assertEquals(AutomixTransitionTool.VOCAL_HANDOFF, plan.tool)
        assertEquals(285_000L, plan.mixOutMs)
        assertEquals(0L, plan.cueInMs)
        assertTrue(plan.handoffFraction * plan.durationMs >= 2000f)
        val gains = TransitionEnvelopes.gains(plan.tool, plan.handoffFraction - 0.02f, plan.handoffFraction)
        assertEquals(1f, gains.first, 0.001f)
        assertTrue(gains.second <= 0.12f)
    }

    @Test fun unknownOrVocalIncomingLeadCannotEnableHandoff() {
        val outgoing = from().copy(vocalSections = listOf(VocalSection(270_000, 287_000, 0.9f),
            VocalSection(287_000, 300_000, 0.01f)))
        assertNotEquals(AutomixTransitionTool.VOCAL_HANDOFF,
            TransitionPlanner.plan(outgoing, to().copy(vocalSections = emptyList()), AutomixMode.AUTO_DJ).tool)
        assertNotEquals(AutomixTransitionTool.VOCAL_HANDOFF,
            TransitionPlanner.plan(outgoing, to().copy(vocalSections = listOf(VocalSection(0, 24_000, 0.9f))), AutomixMode.AUTO_DJ).tool)
    }

    @Test fun incompatibleInstrumentalGroovesUseShortMeasuredBeatCrossfade() {
        val plan = TransitionPlanner.plan(from(), to(160f), AutomixMode.AUTO_DJ)
        assertEquals(AutomixTransitionTool.BEAT_CUT, plan.tool)
        assertTrue(plan.durationMs in 1000L..2000L)
        assertTrue(MusicalCueSelector.isMeasuredBeat(from(), plan.mixOutMs))
        assertTrue(MusicalCueSelector.isMeasuredBeat(to(160f), plan.cueInMs))
        assertEquals(1f, plan.incomingTempoRatio, 0f)
    }

    @Test fun incompatibleVocalGroovesUseFiniteTempoEchoAtNaturalSpeed() {
        val outgoing = from().copy(vocalSections = listOf(VocalSection(270_000, 300_000, 0.9f)))
        val incoming = to(160f).copy(vocalSections = listOf(VocalSection(0, 24_000, 0.9f)))
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ)
        assertEquals(AutomixTransitionTool.ECHO_OUT, plan.tool)
        assertEquals(500f, plan.echoDelayMs, 0.01f)
        assertTrue(plan.durationMs in 2500L..4500L)
        assertEquals(1f, plan.outgoingTempoRatio, 0f)
        assertEquals(250f, TransitionPlanner.plan(outgoing.copy(energy = 0.9f), incoming, AutomixMode.AUTO_DJ).echoDelayMs, 0.01f)
    }

    @Test fun unreliableBeatsCannotEnableBeatCutOrTempoEcho() {
        val plan = TransitionPlanner.plan(from().copy(beatSections = emptyList()), to(160f), AutomixMode.AUTO_DJ)
        assertNotEquals(AutomixTransitionTool.BEAT_CUT, plan.tool)
        assertNotEquals(AutomixTransitionTool.ECHO_OUT, plan.tool)
    }

    @Test fun moderateMeasuredRhythmAndEnergyChangeEnableShortMixWithoutTempoStretch() {
        val outgoing = from().copy(beatSections = from().beatSections.map { it.copy(confidence = 0.5f) })
        val incoming = to(122f).copy(energy = 0.45f)
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ)
        assertEquals(AutomixTransitionTool.BEAT_CUT, plan.tool)
        assertEquals(1f, plan.outgoingTempoRatio, 0f)
        assertEquals(1f, plan.incomingTempoRatio, 0f)
    }

    @Test fun moderateVocalConflictEnablesEchoEvenWithMatchedTempos() {
        val outgoing = from().copy(vocalSections = listOf(VocalSection(270_000, 300_000, 0.45f)))
        val incoming = to().copy(vocalSections = listOf(VocalSection(0, 24_000, 0.45f)))
        assertEquals(AutomixTransitionTool.ECHO_OUT,
            TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ).tool)
    }

    @Test fun changingNextTrackRebuildsOutgoingPointForItsVocalEntry() {
        val outgoing = from().copy(durationMs = 360_000L, mixOutMs = 300_000L,
            vocalSections = listOf(VocalSection(270_000, 300_000, 0.01f),
                VocalSection(300_000, 304_000, 0.9f), VocalSection(304_000, 308_000, 0.01f),
                VocalSection(308_000, 360_000, 0.9f)))
        val instrumental = to()
        val vocal = to().copy(songId = 3, vocalSections = listOf(VocalSection(0, 24_000, 0.9f)))
        val first = TransitionPlanner.plan(outgoing, instrumental, AutomixMode.AUTO_DJ)
        val second = TransitionPlanner.plan(outgoing, vocal, AutomixMode.AUTO_DJ)
        assertNotEquals(first.mixOutMs, second.mixOutMs)
        assertTrue((MusicalCueSelector.vocalRisk(outgoing, second.mixOutMs, second.mixOutMs + 3000L) ?: 1f) < 0.20f)
        assertTrue(kotlin.math.abs(second.mixOutMs - first.mixOutMs) <= 6000L)
        assertSame(first, TransitionPlanner.plan(outgoing, instrumental, AutomixMode.AUTO_DJ))
    }

    @Test fun autoMiddleExitKeepsIncomingInIntroDespiteAttractiveCore() {
        val outgoing = from().copy(midMixConfidence = 0f,
            beatSections = from().beatSections + beats(156_000, 210_000, 120f),
            vocalSections = listOf(VocalSection(156_000, 210_000, 0.05f)))
        val incoming = to().copy(deepCueInMs = 8000L,
            beatSections = to().beatSections + beats(144_000, 180_000, 120f),
            vocalSections = to().vocalSections + VocalSection(144_000, 180_000, 0.05f))
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ)
        assertTrue(plan.mixOutMs in 156_000L..210_000L)
        assertTrue(plan.cueInMs in 0L..24_000L)
        assertNotEquals(AutomixTransitionTool.ECHO_OUT, plan.tool)
        assertEquals(plan.cueInMs, AutomixQueueSelector.buildSavedTransition(1, 2,
            outgoing, incoming, AutomixMode.AUTO_DJ).cueInMs)
    }

    @Test fun deepEntryCannotReuseAnAlreadyPassedMiddleExit() {
        val outgoing = from().copy(beatSections = from().beatSections + beats(156_000, 210_000, 120f),
            vocalSections = listOf(VocalSection(156_000, 210_000, 0.05f),
            VocalSection(270_000, 300_000, 0.05f)))
        val initial = TransitionPlanner.plan(outgoing, to(), AutomixMode.AUTO_DJ)
        assertTrue(initial.mixOutMs < 210_000L)
        val deepEntry = TransitionPlanner.plan(outgoing, to(), AutomixMode.AUTO_DJ, entryPositionMs = 175_000L)
        assertTrue(deepEntry.mixOutMs >= 220_000L)
    }

    @Test fun incomingCoreLeavesSpaceForAtLeastFortyFiveSecondsBeforeOutro() {
        val incoming = to().copy(mixOutMs = 160_000L,
            vocalSections = listOf(VocalSection(140_000, 180_000, 0.01f)))
        val cue = MusicalCueSelector.djIncoming(incoming, 0L, 8500L, 0.8f)
        assertTrue(cue <= 115_000L)
    }

    @Test fun everyModeAndManualNextBoundLegacyDeepCuesToIntro() {
        val incoming = to().copy(cueInMs = 140_000L, deepCueInMs = 150_000L,
            vocalSections = listOf(VocalSection(140_000L, 180_000L, 0.01f)))
        for (mode in listOf(AutomixMode.AUTO_DJ, AutomixMode.CLASSIC_OUTRO, AutomixMode.QUICK_MID_MIX)) {
            assertTrue(TransitionPlanner.plan(from(), incoming, mode).cueInMs in 0L..24_000L)
            assertTrue(TransitionPlanner.plan(from(), incoming, mode, 5500L, 60_000L).cueInMs in 0L..24_000L)
        }
    }

    @Test fun queueMetadataAndPlaybackUseTheSameToolCueAndDuration() {
        val outgoing = from()
        val incoming = to(160f)
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ)
        val saved = AutomixQueueSelector.buildSavedTransition(1, 2, outgoing, incoming, AutomixMode.AUTO_DJ)
        assertEquals(plan.tool, saved.transitionTool)
        assertEquals(plan.durationMs, saved.overlapDurationMs)
        assertEquals(plan.cueInMs, saved.cueInMs)
    }

    @Test fun refreshedAnalysisInvalidatesPreviewWithoutReanalysingAudio() {
        val outgoing = from()
        val incoming = to(160f)
        val first = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ)
        assertSame(first, TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ))
        val refreshed = outgoing.copy(beatSections = emptyList())
        assertNotEquals(first.tool, TransitionPlanner.plan(refreshed, incoming, AutomixMode.AUTO_DJ).tool)
    }

    @Test fun manualSkipUsesActualPositionAndDoesNotBorrowAnUnmeasuredFutureBeatGrid() {
        val plan = TransitionPlanner.plan(from(), to(160f), AutomixMode.AUTO_DJ, 5500L, 60_000L)
        assertEquals(60_000L, plan.mixOutMs)
        assertEquals(1f, plan.outgoingTempoRatio, 0f)
        assertNotEquals(AutomixTransitionTool.BEAT_CUT, plan.tool)
    }

    @Test fun envelopeValuesStayFiniteBoundedAndIncomingEndsAtFullLevel() {
        for (tool in AutomixTransitionTool.entries) {
            for (step in 0..100) {
                val (out, incoming) = TransitionEnvelopes.gains(tool, step / 100f)
                assertTrue(out.isFinite() && out in 0f..1f)
                assertTrue(incoming.isFinite() && incoming in 0f..1f)
            }
            assertEquals(1f, TransitionEnvelopes.gains(tool, 1f).second, 0.001f)
        }
    }

    @Test fun confidentBeatsWithEnergyJumpKeepClubHighPassRiserInsteadOfBeatCut() {
        val outgoing = from().copy(energy = 0.55f)
        val incoming = to(124f).copy(energy = 0.85f)
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ)
        assertEquals(AutomixTransitionTool.HIGH_PASS_RISER_SLAM, plan.tool)
        assertTrue(plan.durationMs >= 8500L)
    }

    @Test fun driftingOrUncertainTempoFallsBackToSilkyEqualPowerCrossfade() {
        val liveJazzOut = from().copy(
            energy = 0.72f,
            beatSections = listOf(BeatSection(270_000, 300_000, 128f, 0.30f, listOf(271_000, 272_000)))
        )
        val bangerIn = to(128f).copy(energy = 0.88f)
        val plan = TransitionPlanner.plan(liveJazzOut, bangerIn, AutomixMode.AUTO_DJ)
        assertEquals(AutomixTransitionTool.SILKY_WARM_ISOLATOR, plan.tool)
        assertEquals(1f, plan.outgoingTempoRatio, 0f)
        assertEquals(1f, plan.incomingTempoRatio, 0f)
    }

    @Test fun smartShufflePenalizesSameArtistRepetition() {
        fun song(id: Long, artist: String): com.sona.player.data.model.Song {
            val cls = Class.forName("sun.misc.Unsafe")
            val unsafe = cls.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
            val inst = cls.getMethod("allocateInstance", Class::class.java)
                .invoke(unsafe, com.sona.player.data.model.Song::class.java) as com.sona.player.data.model.Song
            for ((name, value) in listOf("id" to id, "title" to "Track $id", "artist" to artist, "album" to "Album", "durationMs" to 200_000L)) {
                com.sona.player.data.model.Song::class.java.getDeclaredField(name).apply {
                    isAccessible = true
                    set(inst, value)
                }
            }
            return inst
        }
        val currentSong = song(1L, "Artist A")
        val sameArtistSong = song(2L, "Artist A")
        val diffArtistSong = song(3L, "Artist B")
        val a1 = from().copy(songId = 1L, bpm = 120f, energy = 0.70f)
        val a2 = to(120f).copy(songId = 2L, bpm = 120f, energy = 0.70f)
        val a3 = to(121f).copy(songId = 3L, bpm = 121f, energy = 0.71f)
        val map = mapOf(1L to a1, 2L to a2, 3L to a3)
        val match = AutomixQueueSelector.findBestNextTrack(
            currentSong = currentSong,
            currentAnalysis = a1,
            queue = listOf(currentSong, sameArtistSong, diffArtistSong),
            currentIndex = 0,
            analysisProvider = { map[it] }
        )
        assertNotNull(match)
        assertEquals(3L, match!!.song.id)
    }

    @Test fun vinylBrakeEnvelopesAndSelectionOnSteepEnergyDropWithWideTempoGap() {
        val highEnergyOut = from().copy(energy = 0.78f, bpm = 130f)
        val chillIn = to(95f).copy(energy = 0.38f, bpm = 95f)
        val selectedTool = AutomixQueueSelector.selectOptimalTransitionTool(highEnergyOut, chillIn)
        assertEquals(AutomixTransitionTool.VINYL_BRAKE, selectedTool)

        val plan = TransitionPlanner.plan(highEnergyOut, chillIn, AutomixMode.CLASSIC_OUTRO)
        assertEquals(AutomixTransitionTool.VINYL_BRAKE, plan.tool)
        assertTrue(plan.durationMs in 3000L..5000L)

        // Gain envelopes: outgoing remains high before t=0.62, then rapidly decelerates to 0
        val (earlyOut, earlyIn) = TransitionEnvelopes.gains(AutomixTransitionTool.VINYL_BRAKE, 0.40f)
        assertTrue(earlyOut > 0.85f)
        assertTrue(earlyIn < 0.35f)

        val (brakeOut, brakeIn) = TransitionEnvelopes.gains(AutomixTransitionTool.VINYL_BRAKE, 0.90f)
        assertTrue(brakeOut < 0.15f)
        assertTrue(brakeIn > 0.80f)
    }

    @Test fun vocalDuckingActivatesOnlyWhenBothTracksHaveVocalClash() {
        val vocalOut = from().copy(vocalSections = listOf(VocalSection(270_000, 300_000, 0.85f)))
        val vocalIn = to(120f).copy(vocalSections = listOf(VocalSection(0, 24_000, 0.85f)))
        val instrumentalIn = to(120f).copy(vocalSections = listOf(VocalSection(0, 24_000, 0.05f)))

        val clashingPlan = TransitionPlanner.plan(vocalOut, vocalIn, AutomixMode.CLASSIC_OUTRO)
        assertTrue("Vocal ducking should be active when both tracks clash", clashingPlan.vocalDuckingActive)

        val cleanPlan = TransitionPlanner.plan(vocalOut, instrumentalIn, AutomixMode.CLASSIC_OUTRO)
        assertFalse("Vocal ducking should NOT be active when incoming is instrumental", cleanPlan.vocalDuckingActive)
    }

    @Test fun syncedTransitionDurationQuantizesToEvenBarsAndPrefersDownbeatStart() {
        val outSection = BeatSection(270_000, 300_000, 128f, 0.95f,
            (270_000L..300_000L step 469L).toList(), downbeatPhase = 2)
        val outgoing = from().copy(bpm = 128f, beatSections = listOf(outSection))
        val incoming = to(128f)
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO)
        val twoBarsMs = (60_000.0 / 128.0) * 8.0
        val remainder = plan.durationMs % twoBarsMs
        assertTrue("durationMs=${plan.durationMs} should be near even bars ($twoBarsMs)",
            remainder < 15.0 || twoBarsMs - remainder < 15.0)

        val nextDownbeat = MusicalCueSelector.nextBeatForStart(outgoing, 270_100L, 270_100L, preferDownbeat = true)
        assertNotNull(nextDownbeat)
        assertTrue(MusicalCueSelector.isDownbeat(outgoing, nextDownbeat!!))
    }

    @Test fun highPassRiserSlamDoesNotTriggerOnFlatHighEnergyTracks() {
        val outgoing = from().copy(energy = 0.80f, bpm = 128f,
            beatSections = listOf(beats(270_000, 300_000, 128f)))
        val incoming = to(128f).copy(energy = 0.80f)
        val tool = AutomixQueueSelector.selectOptimalTransitionTool(outgoing, incoming)
        assertEquals(AutomixTransitionTool.BASS_SWAP_DROP, tool)
    }

    @Test fun harshCamelotKeyClashSelectsFilterEchoWashWhenStrict() {
        val outgoing = from().copy(keyIndex = 0, keyConfidence = 0.9f)
        val incoming = to(120f).copy(keyIndex = 6, keyConfidence = 0.9f)
        val strictTool = AutomixQueueSelector.selectOptimalTransitionTool(
            outgoing, incoming, preferences = AutomixPreferences(harmonicMixingStrict = true))
        val relaxedTool = AutomixQueueSelector.selectOptimalTransitionTool(
            outgoing, incoming, preferences = AutomixPreferences(harmonicMixingStrict = false))
        assertEquals(AutomixTransitionTool.FILTER_ECHO_WASH, strictTool)
        assertEquals(AutomixTransitionTool.BASS_SWAP_DROP, relaxedTool)
    }

    @Test fun tempoScaledMaxAvailPreventsOverlapExceedingRemainingSource() {
        val outgoing = from().copy(mixOutMs = 292_500L, durationMs = 300_000L,
            beatSections = listOf(beats(270_000, 300_000, 120f)))
        val incoming = to(130f) // outgoingTempoRatio > 1.0
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO)
        val sourceConsumed = (plan.durationMs * plan.outgoingTempoRatio).toLong()
        assertTrue("sourceConsumed=$sourceConsumed exceeds remaining=${outgoing.durationMs - plan.mixOutMs}",
            sourceConsumed <= outgoing.durationMs - plan.mixOutMs + 50L)
    }

    @Test fun harshKeyClashPrefersShortDownbeatCutOverLongHarmonicBlend() {
        val outgoing = from().copy(keyIndex = 0, keyConfidence = 0.95f)
        val incoming = to(120f).copy(keyIndex = 6, keyConfidence = 0.95f)
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO,
            preferences = AutomixPreferences(harmonicMixingStrict = true))
        assertTrue("Expected short bridge on harsh key clash, got ${plan.tool}",
            plan.tool == AutomixTransitionTool.DOWNBEAT_DROP_CUT || plan.tool == AutomixTransitionTool.ECHO_OUT)
    }

    @Test fun localLoudnessEnergyDrivesToolSelectionAtMixPoint() {
        val outgoing = from().copy(energy = 0.85f,
            loudnessSections = listOf(LoudnessSection(270_000, 300_000, -24f, 0.4f)))
        val incoming = to(120f).copy(energy = 0.55f,
            loudnessSections = listOf(LoudnessSection(0, 24_000, -8f, 0.9f)))
        val tool = AutomixQueueSelector.selectOptimalTransitionTool(outgoing, incoming)
        assertEquals(AutomixTransitionTool.HIGH_PASS_RISER_SLAM, tool)
    }

    @Test fun antiRepetitionSwitchesToNearTieRunnerUpWhenPreviousToolMatches() {
        val outgoing = from().copy(bpm = 124f, beatSections = listOf(beats(270_000, 300_000, 124f)))
        val incoming = to(124f)
        val first = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO)
        val second = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO, previousTool = first.tool)
        assertNotEquals(first.tool, second.tool)
        val saved = AutomixQueueSelector.buildSavedTransition(
            1, 2, outgoing, incoming, AutomixMode.CLASSIC_OUTRO, previousTool = first.tool
        )
        assertEquals(second.tool, saved.transitionTool)
    }

    @Test fun beatlessMeasuredVocalClashAllowsUnquantizedEchoOut() {
        val outgoing = from().copy(beatSections = emptyList(),
            vocalSections = listOf(VocalSection(270_000, 300_000, 0.90f)))
        val incoming = to(120f).copy(beatSections = emptyList(),
            vocalSections = listOf(VocalSection(0, 24_000, 0.90f)))
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO)
        assertEquals(AutomixTransitionTool.ECHO_OUT, plan.tool)
        assertEquals(320f, plan.echoDelayMs, 0.01f)
    }

    @Test fun customTransitionOverrideForcesToolDurationAndCues() {
        val outgoing = from().copy(bpm = 124f, energy = 0.7f)
        val incoming = to(124f).copy(energy = 0.72f)
        val override = CustomTransitionOverride(
            fromSongId = outgoing.songId,
            toSongId = incoming.songId,
            tool = AutomixTransitionTool.VINYL_BRAKE,
            durationMs = 4500L,
            mixOutMs = 210_000L,
            cueInMs = 12_000L
        )
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ, override = override)
        assertEquals(AutomixTransitionTool.VINYL_BRAKE, plan.tool)
        assertEquals(4500L, plan.durationMs)
        assertEquals(210_000L, plan.mixOutMs)
        assertEquals(12_000L, plan.cueInMs)
        assertEquals(1f, plan.outgoingTempoRatio, 0f)
        assertEquals(1f, plan.incomingTempoRatio, 0f)
    }

    @Test fun libraryTrackFilterMatchesBpmEnergyAndCamelotKey() {
        val analysis = from().copy(bpm = 128f, energy = 0.78f, keyIndex = 0, keyConfidence = 0.9f)
        val expectedKey = analysis.musicalKey!!.camelotLabel
        val matchingFilter = com.sona.player.data.model.LibraryTrackFilter(
            bpm = com.sona.player.data.model.BpmFilter.UPBEAT_120_135,
            energy = com.sona.player.data.model.EnergyFilter.HIGH,
            camelotKey = expectedKey
        )
        assertTrue(matchingFilter.matches(analysis))
        assertFalse(matchingFilter.matches(null))
        assertFalse(matchingFilter.copy(bpm = com.sona.player.data.model.BpmFilter.CHILL_UNDER_100).matches(analysis))
        assertFalse(matchingFilter.copy(energy = com.sona.player.data.model.EnergyFilter.LOW).matches(analysis))
        assertFalse(matchingFilter.copy(camelotKey = "12B").matches(analysis))
    }

    @Test fun customTransitionCurvesEvaluateAndRoundTripSerialize() {
        val (chopOut, chopIn) = CustomTransitionCurves.stutterChop(4)
        val curves = CustomTransitionCurves(
            outVolume = chopOut,
            inVolume = chopIn,
            outFilter = listOf(CurvePoint(0f, 0.5f), CurvePoint(1f, 0.1f)),
            outBass = listOf(CurvePoint(0f, 1f), CurvePoint(1f, 0f))
        )
        assertEquals(1f, curves.evalOutVolume(0.02f)!!, 0.01f)
        assertEquals(0f, curves.evalInVolume(0.02f)!!, 0.01f)
        assertEquals(0f, curves.evalOutVolume(0.18f)!!, 0.01f)
        assertEquals(1f, curves.evalInVolume(0.18f)!!, 0.01f)
        assertEquals(0.3f, curves.evalOutFilter(0.5f)!!, 0.01f)
        assertEquals(0.5f, curves.evalOutBass(0.5f)!!, 0.01f)

        val serialized = curves.serialize()
        assertNotNull(serialized)
        val restored = CustomTransitionCurves.deserialize(serialized)
        assertNotNull(restored)
        assertEquals(curves.evalOutVolume(0.18f)!!, restored!!.evalOutVolume(0.18f)!!, 0.01f)
        assertEquals(curves.evalOutFilter(0.5f)!!, restored.evalOutFilter(0.5f)!!, 0.01f)
        assertEquals(curves.evalOutBass(0.5f)!!, restored.evalOutBass(0.5f)!!, 0.01f)
    }

    @Test fun bpmMatcherComputesDirectHalfDoubleAndMidpointRatios() {
        val direct = BpmMatcher.matchRatio(100f, 120f)!!
        assertEquals(1.20f, direct, 0.001f)

        val doubleTime = BpmMatcher.matchRatio(140f, 70f)!!
        assertEquals(1.0f, doubleTime, 0.001f)

        val (midA, midB) = BpmMatcher.meetInMiddle(120f, 130f)!!
        assertEquals(125f / 120f, midA, 0.001f)
        assertEquals(125f / 130f, midB, 0.001f)
    }

    @Test fun customSpeedOverridesApplyInTransitionPlanner() {
        val outgoing = from().copy(bpm = 120f)
        val incoming = to(130f)
        val override = CustomTransitionOverride(
            fromSongId = outgoing.songId,
            toSongId = incoming.songId,
            outgoingSpeedRatio = 1.05f,
            incomingSpeedRatio = 0.96f
        )
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ, override = override)
        assertEquals(1.05f, plan.outgoingTempoRatio, 0.001f)
        assertEquals(0.96f, plan.incomingTempoRatio, 0.001f)
    }

    @Test fun tempoCurveMappingAndSerializationRoundTrip() {
        assertEquals(1.0f, CustomTransitionCurves.normalizedToRatio(0.5f), 0.001f)
        assertEquals(0.75f, CustomTransitionCurves.normalizedToRatio(0.0f), 0.001f)
        assertEquals(1.35f, CustomTransitionCurves.normalizedToRatio(1.0f), 0.001f)
        val roundTripRatio = CustomTransitionCurves.normalizedToRatio(
            CustomTransitionCurves.ratioToNormalized(1.18f)
        )
        assertEquals(1.18f, roundTripRatio, 0.001f)

        val curves = CustomTransitionCurves(
            outTempo = listOf(CurvePoint(0f, 0.5f), CurvePoint(1f, CustomTransitionCurves.ratioToNormalized(1.20f))),
            inTempo = listOf(CurvePoint(0f, CustomTransitionCurves.ratioToNormalized(0.90f)), CurvePoint(1f, 0.5f))
        )
        assertEquals(1.10f, curves.evalOutTempoRatio(0.5f)!!, 0.01f)
        assertEquals(0.95f, curves.evalInTempoRatio(0.5f)!!, 0.01f)

        val restored = CustomTransitionCurves.deserialize(curves.serialize())!!
        assertEquals(1.10f, restored.evalOutTempoRatio(0.5f)!!, 0.01f)
        assertEquals(0.95f, restored.evalInTempoRatio(0.5f)!!, 0.01f)
    }

    @Test fun customShapingPreventsShortBeatCutOrDryKillOnLargeBpmGap() {
        val outgoing = from().copy(bpm = 142f, beatSections = listOf(beats(260_000, 300_000, 142f)))
        val incoming = to(126f)
        val curves = CustomTransitionCurves(
            outVolume = listOf(CurvePoint(0f, 1f), CurvePoint(1f, 0f)),
            inVolume = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
        )
        val overrideWithCurves = CustomTransitionOverride(
            fromSongId = outgoing.songId,
            toSongId = incoming.songId,
            curves = curves
        )
        val planCurves = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ, override = overrideWithCurves)
        val destructiveTools = setOf(
            AutomixTransitionTool.BEAT_CUT,
            AutomixTransitionTool.DOWNBEAT_DROP_CUT,
            AutomixTransitionTool.ECHO_OUT,
            AutomixTransitionTool.VINYL_BRAKE,
            AutomixTransitionTool.BEAT_ROLL_DROP
        )
        assertFalse("Unexpected destructive tool ${planCurves.tool}", planCurves.tool in destructiveTools)
        assertTrue("durationMs=${planCurves.durationMs} should not be shrunk", planCurves.durationMs >= 4000L)

        val overrideWithTempo = CustomTransitionOverride(
            fromSongId = outgoing.songId,
            toSongId = incoming.songId,
            outgoingSpeedRatio = 126f / 142f
        )
        val planTempo = TransitionPlanner.plan(outgoing, incoming, AutomixMode.AUTO_DJ, override = overrideWithTempo)
        assertFalse("Unexpected destructive tool ${planTempo.tool}", planTempo.tool in destructiveTools)
        assertTrue("durationMs=${planTempo.durationMs} should not be shrunk", planTempo.durationMs >= 4000L)
    }

    @Test fun matchedCompatibleTracksDoNotSwitchToDropCutOnAntiRepetition() {
        val outgoing = from().copy(bpm = 124f, energy = 0.7f, keyIndex = 0, keyConfidence = 0.9f,
            beatSections = listOf(beats(270_000, 300_000, 124f)))
        val incoming = to(124f).copy(energy = 0.7f, keyIndex = 7, keyConfidence = 0.9f)
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO,
            previousTool = AutomixTransitionTool.BASS_SWAP_DROP)
        assertNotEquals("Should use smooth blend instead of Drop Cut on compatible pair",
            AutomixTransitionTool.DOWNBEAT_DROP_CUT, plan.tool)
        assertEquals(AutomixTransitionTool.SILKY_WARM_ISOLATOR, plan.tool)
    }

    @Test fun matchedCleanTracksDoNotPickEchoOutOverSmoothBlend() {
        val outgoing = from().copy(bpm = 124f, energy = 0.7f, keyIndex = 0, keyConfidence = 0.9f,
            beatSections = listOf(beats(270_000, 300_000, 124f)))
        val incoming = to(124f).copy(energy = 0.7f, keyIndex = 7, keyConfidence = 0.9f)
        val plan = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO)
        assertNotEquals(AutomixTransitionTool.ECHO_OUT, plan.tool)
    }

    @Test fun consecutiveSyncedVocalTracksBreakEchoOutStreak() {
        val outgoing = from().copy(bpm = 124f, energy = 0.7f, keyIndex = 0, keyConfidence = 0.9f,
            beatSections = listOf(beats(270_000, 300_000, 124f)),
            vocalSections = listOf(VocalSection(270_000, 300_000, 0.55f)))
        val incoming = to(124f).copy(energy = 0.7f, keyIndex = 7, keyConfidence = 0.9f,
            vocalSections = listOf(VocalSection(0, 24_000, 0.55f)))
        val first = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO)
        assertEquals(AutomixTransitionTool.ECHO_OUT, first.tool)
        val second = TransitionPlanner.plan(outgoing, incoming, AutomixMode.CLASSIC_OUTRO,
            previousTool = AutomixTransitionTool.ECHO_OUT)
        assertNotEquals("Should break consecutive ECHO_OUT streak on synced compatible pair",
            AutomixTransitionTool.ECHO_OUT, second.tool)
        assertTrue("Expected vocal-ducked smooth blend, got ${second.tool}",
            second.tool == AutomixTransitionTool.FILTER_ECHO_WASH || second.tool == AutomixTransitionTool.SILKY_WARM_ISOLATOR)
        assertTrue(second.vocalDuckingActive)
    }
}

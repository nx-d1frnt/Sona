package com.sona.player.automix

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VocalDetectorTest {

    @Test
    fun frameVocalScoreCombinesSpeechAndSingingSafely() {
        assertEquals(0.85f, VocalDetector.frameVocalScore(0.85f, 0.2f), 0.001f)
        assertEquals(0.92f, VocalDetector.frameVocalScore(0.1f, 0.92f), 0.001f)
        assertEquals(0f, VocalDetector.frameVocalScore(0f, 0f), 0.001f)
        assertEquals(1.0f, VocalDetector.frameVocalScore(Float.NaN, 1.4f), 0.001f)
        assertEquals(0f, VocalDetector.frameVocalScore(Float.NEGATIVE_INFINITY, Float.NaN), 0.001f)
    }

    @Test
    fun smoothAveragesNeighborsWithoutExceedingBounds() {
        val smoothed = VocalDetector.smooth(floatArrayOf(0f, 0f, 1f, 0f, 0f), width = 5)
        assertArrayEquals(floatArrayOf(1f / 3f, 0.25f, 0.2f, 0.25f, 1f / 3f), smoothed, 0.001f)
        assertEquals(0, VocalDetector.smooth(FloatArray(0), width = 5).size)
    }

    @Test
    fun aggregateSectionsAreContiguousAndZeroDigitalSilence() {
        val samples = FloatArray(16_000) { i ->
            if (i in 4_000 until 8_000) 0.2f else 0f
        }
        val frames = FloatArray(KaldiFbank.frameCount(samples.size)) { 0.85f }
        val sections = VocalDetector.aggregateSections(1_000L, samples, frames, sectionMs = 250L)

        assertEquals(4, sections.size)
        assertEquals(1_000L, sections.first().startMs)
        assertEquals(2_000L, sections.last().endMs)
        assertTrue(sections.zipWithNext().all { (a, b) -> a.endMs == b.startMs })

        assertEquals(0f, sections[0].score, 0.0001f)
        assertEquals(0.85f, sections[1].score, 0.0001f)
        assertEquals(0f, sections[2].score, 0.0001f)
        assertEquals(0f, sections[3].score, 0.0001f)
    }

    @Test
    fun aggregateSectionsHandlesShortTailWithoutDroppingCoverage() {
        val samples = FloatArray(4_800) { 0.1f } // 300 ms -> 250 ms + 50 ms tail
        val frames = FloatArray(KaldiFbank.frameCount(samples.size)) { 0.7f }
        val sections = VocalDetector.aggregateSections(500L, samples, frames, sectionMs = 250L)

        assertEquals(2, sections.size)
        assertEquals(VocalSection(500L, 750L, 0.7f), sections[0])
        assertEquals(VocalSection(750L, 800L, 0.7f), sections[1])
    }

    @Test
    fun trackAnalysisComputesVocalPercentageCorrectly() {
        val analysisWithVocals = TrackAnalysis(
            songId = 1L,
            bpm = 120f,
            energy = 0.5f,
            cueInMs = 0L,
            mixOutMs = 180_000L,
            crossfadeDurationMs = 10_000L,
            durationMs = 200_000L,
            vocalSections = listOf(
                VocalSection(0L, 10_000L, 0.85f),
                VocalSection(10_000L, 20_000L, 0.05f)
            )
        )
        assertEquals(50, analysisWithVocals.vocalPercentage)

        val instrumentalAnalysis = analysisWithVocals.copy(
            songId = 3L,
            vocalSections = listOf(
                VocalSection(0L, 10_000L, 0.05f),
                VocalSection(10_000L, 20_000L, 0.08f)
            )
        )
        assertEquals(0, instrumentalAnalysis.vocalPercentage)

        val unanalyzedAnalysis = analysisWithVocals.copy(songId = 4L, vocalSections = emptyList())
        assertNull(unanalyzedAnalysis.vocalPercentage)
    }

    @Test
    fun vocalCoverageUsesTimeAndLeavesUnsampledAudioUnknown() {
        assertEquals(
            0.75,
            VocalActivity.ratio(
                listOf(
                    VocalSection(0, 30_000, 0.6f),
                    VocalSection(150_000, 160_000, 0.05f)
                ),
                200_000
            )!!,
            0.0001
        )
        assertNull(VocalActivity.ratio(emptyList(), 200_000))
    }

    @Test
    fun vocalCoverageDoesNotDoubleCountOverlappingWindows() {
        assertEquals(
            0.5,
            VocalActivity.ratio(
                listOf(
                    VocalSection(0, 20_000, 0.05f),
                    VocalSection(0, 10_000, 0.8f),
                    VocalSection(5_000, 10_000, 0.8f)
                ),
                20_000
            )!!,
            0.0001
        )
    }

    @Test
    fun vocalCoverageIgnoresInvalidSectionsAndClipsToTrack() {
        assertNull(
            VocalActivity.ratio(
                listOf(
                    VocalSection(0, 1000, Float.NaN),
                    VocalSection(0, 1000, Float.POSITIVE_INFINITY),
                    VocalSection(1000, 0, 0.8f)
                ),
                20_000
            )
        )
        assertEquals(
            0.5,
            VocalActivity.ratio(
                listOf(
                    VocalSection(-1000, 10_000, 0.8f),
                    VocalSection(10_000, 30_000, 0.05f)
                ),
                20_000
            )!!,
            0.0001
        )
        assertEquals(0.0, VocalActivity.ratio(listOf(VocalSection(0, 1000, 0.49f)), 1000)!!, 0.0001)
    }

    @Test
    fun legacyVocalScoresRemainUnknownUntilRefreshed() {
        val legacy = TrackAnalysis(
            1, 120f, 0.5f, 0, 180_000, 10_000, 200_000,
            vocalSections = listOf(VocalSection(0, 10_000, 0.01f)), vocalAnalysisVersion = 0
        )
        assertFalse(legacy.hasCurrentVocalAnalysis)
        assertNull(legacy.vocalPercentage)
        assertNull(MusicalCueSelector.vocalRisk(legacy, 0, 1000))

        val previousVersion = legacy.copy(vocalAnalysisVersion = 4)
        assertFalse(previousVersion.hasCurrentVocalAnalysis)

        val refreshed = legacy.copy(
            vocalSections = listOf(VocalSection(0, 10_000, 0.9f)),
            vocalAnalysisVersion = VocalActivity.VERSION
        )
        assertTrue(refreshed.hasCurrentVocalAnalysis)
        assertEquals(100, refreshed.vocalPercentage)
    }

    @Test
    fun aggregateSectionsMatchesExactFrameCenterBoundaries() {
        val samples = FloatArray(3 * 16_000) { 0.15f }
        val frames = FloatArray(KaldiFbank.frameCount(samples.size)) { f ->
            val centerMs = (f * KaldiFbank.FRAME_SHIFT + KaldiFbank.FRAME_LENGTH / 2) * 1000L / KaldiFbank.SAMPLE_RATE
            if (centerMs in 1000L until 2000L) 0.9f else 0.1f
        }
        val sections = VocalDetector.aggregateSections(0L, samples, frames, sectionMs = 250L)
        assertEquals(12, sections.size)
        for (sec in sections) {
            val expected = if (sec.startMs in 1000L until 2000L) 0.9f else 0.1f
            assertEquals("section ${sec.startMs}..${sec.endMs}", expected, sec.score, 0.001f)
        }
    }
}

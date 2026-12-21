package com.sona.player.automix

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class BeatTrackerTest {
    private fun clicks(bpm: Double, offsetMs: Long = 137L, seconds: Int = 18): AudioWindow {
        val samples = FloatArray(seconds * 16_000)
        var beat = offsetMs / 1000.0
        while (beat < seconds - 0.1) {
            val start = (beat * 16_000).roundToInt()
            for (i in 0 until 800) {
                samples[start + i] += (sin(2 * PI * 100 * i / 16_000) * exp(-i / 180.0) * 0.8).toFloat()
            }
            beat += 60.0 / bpm
        }
        return AudioWindow(100_000L, samples)
    }

    @Test fun findsTempoAndPhaseOnRegularKickPattern() {
        for (bpm in listOf(90.0, 120.0, 140.0)) {
            val section = requireNotNull(BeatTracker.analyze(clicks(bpm)))
            assertEquals(bpm, section.bpm.toDouble(), 2.5)
            assertTrue("confidence=${section.confidence} at $bpm", section.confidence >= 0.65f)
            assertTrue(section.beatsMs.size >= 12)
            for (time in section.beatsMs) {
                val cycles = (time - 100_137L) / (60_000 / bpm)
                assertTrue("Beat phase at $time", abs(cycles - cycles.roundToInt()) * (60_000 / bpm) < 40)
            }
        }
    }

    @Test fun silenceAndSustainedToneDoNotProduceConfidentBeatGrid() {
        assertNull(BeatTracker.analyze(AudioWindow(0, FloatArray(160_000))))
        val tone = FloatArray(160_000) { (sin(2 * PI * 440 * it / 16_000) * 0.3).toFloat() }
        assertTrue((BeatTracker.analyze(AudioWindow(0, tone))?.confidence ?: 0f) < 0.65f)
    }

    @Test fun shortAudioRemainsUnknown() {
        assertNull(BeatTracker.analyze(AudioWindow(0, FloatArray(16_000))))
    }

    @Test fun detectsDownbeatAndExtractsPhraseBoundaries() {
        val bpm = 120.0
        val seconds = 20
        val samples = FloatArray(seconds * 16_000)
        var beat = 0.2
        var beatIndex = 0
        while (beat < seconds - 0.2) {
            val start = (beat * 16_000).roundToInt()
            // Accent downbeats (beatIndex % 4 == 0) with 2x kick amplitude
            val amp = if (beatIndex % 4 == 0) 1.0 else 0.4
            for (i in 0 until 800) {
                samples[start + i] += (sin(2 * PI * 80 * i / 16_000) * exp(-i / 160.0) * amp).toFloat()
            }
            beatIndex++
            beat += 60.0 / bpm
        }
        val section = requireNotNull(BeatTracker.analyze(AudioWindow(0L, samples)))
        assertTrue("Expected downbeat phase in 0..3", section.downbeatPhase in 0..3)
        assertTrue("Downbeats must not be empty", section.downbeatsMs.isNotEmpty())
        assertTrue("Phrase boundaries must not be empty", section.phraseBoundaries16Ms.isNotEmpty())
        // Downbeats must be spaced every 4 beats (~2000 ms at 120 BPM)
        val downbeatIntervals = section.downbeatsMs.zipWithNext { a, b -> b - a }
        assertTrue(downbeatIntervals.all { abs(it - 2000L) <= 100L })
    }
    @Test fun missedOnsetDoesNotShiftLaterDownbeatsOrPhrases() {
        val timestamps = (0..40).filter { it != 5 }.map { it * 500L }
        val section = BeatSection(0, 21_000, 120f, 0.9f, timestamps)
        assertEquals((0..40 step 4).map { it * 500L }, section.downbeatsMs)
        assertEquals(listOf(0L, 8000L, 16000L), section.phraseBoundaries16Ms)
        assertEquals(listOf(0L, 16000L), section.phraseBoundaries32Ms)
    }

    @Test fun kickSnare140BpmLocksTempoAndPrefersKickOverSnareForDownbeat() {
        val bpm = 140.0
        val beatSec = 60.0 / bpm
        val seconds = 18
        val samples = FloatArray(seconds * 16_000)
        var beat = 0.2
        var idx = 0
        val rng = java.util.Random(42)
        while (beat < seconds - 0.2) {
            val start = (beat * 16_000).roundToInt()
            if (idx % 2 == 0) {
                // Kick on beats 1 and 3, slightly stronger on beat 1
                val kickAmp = if (idx % 4 == 0) 0.95 else 0.75
                for (i in 0 until 800) {
                    samples[start + i] += (sin(2 * PI * 75 * i / 16_000) * exp(-i / 180.0) * kickAmp).toFloat()
                }
            } else {
                // High-passed broadband snare burst on beats 2 and 4
                var prev = 0.0
                for (i in 0 until 800) {
                    val n = rng.nextDouble() * 2.0 - 1.0
                    val hp = n - prev
                    prev = n
                    samples[start + i] += (hp * exp(-i / 220.0) * 0.45).toFloat()
                }
            }
            idx++
            beat += beatSec
        }
        val section = requireNotNull(BeatTracker.analyze(AudioWindow(0L, samples)))
        assertEquals(bpm, section.bpm.toDouble(), 2.5)
        assertTrue("Expected downbeat on kick, got phase=${section.downbeatPhase}", section.downbeatPhase % 2 == 0)
    }

    @Test fun eightyTwoBpmKickWithQuietEighthNoteHiHatsDoesNotDouble() {
        val bpm = 82.0
        val beatSec = 60.0 / bpm
        val seconds = 20
        val samples = FloatArray(seconds * 16_000)
        var t = 0.2
        var step = 0
        val rng = java.util.Random(7)
        while (t < seconds - 0.2) {
            val start = (t * 16_000).roundToInt()
            if (step % 2 == 0) {
                for (i in 0 until 900) {
                    samples[start + i] += (sin(2 * PI * 70 * i / 16_000) * exp(-i / 200.0) * 0.9).toFloat()
                }
            } else {
                // Quiet eighth-note off-beat hi-hat
                var prev = 0.0
                for (i in 0 until 300) {
                    val n = rng.nextDouble() * 2.0 - 1.0
                    val hp = n - prev
                    prev = n
                    samples[start + i] += (hp * exp(-i / 80.0) * 0.12).toFloat()
                }
            }
            step++
            t += beatSec / 2.0
        }
        val section = requireNotNull(BeatTracker.analyze(AudioWindow(0L, samples)))
        assertEquals(bpm, section.bpm.toDouble(), 3.0)
    }

    @Test fun whiteNoiseDoesNotProduceConfidentBeatGrid() {
        val rng = java.util.Random(42)
        val noise = FloatArray(160_000) { ((rng.nextDouble() * 2.0 - 1.0) * 0.3).toFloat() }
        val section = BeatTracker.analyze(AudioWindow(0L, noise))
        assertTrue("Expected null or low confidence on white noise, got ${section?.confidence}",
            section == null || section.confidence < 0.35f)
    }

    @Test fun dynamicRangeTrackWithQuietIntroAndLoudChorusKeepsHighConfidence() {
        val bpm = 124.0
        val seconds = 20
        val samples = FloatArray(seconds * 16_000)
        var beat = 0.15
        while (beat < seconds - 0.15) {
            val start = (beat * 16_000).roundToInt()
            val amp = if (beat < 10.0) 0.25 else 1.0
            for (i in 0 until 800) {
                samples[start + i] += (sin(2 * PI * 90 * i / 16_000) * exp(-i / 180.0) * amp).toFloat()
            }
            beat += 60.0 / bpm
        }
        val section = requireNotNull(BeatTracker.analyze(AudioWindow(0L, samples)))
        assertEquals(bpm, section.bpm.toDouble(), 2.5)
        assertTrue("confidence=${section.confidence} should stay >= 0.65", section.confidence >= 0.65f)
        assertTrue("Expected beats in quiet half", section.beatsMs.any { it < 9_000L })
        assertTrue("Expected beats in loud half", section.beatsMs.any { it > 11_000L })
    }

    @Test fun selectTrackBpmUsesModerateConfidenceConsensusInsteadOfEnvelopeFallback() {
        val intro = BeatSection(0L, 24_000L, 127.1f, 0.34f, emptyList())
        val core = BeatSection(138_480L, 180_480L, 103.0f, 0.50f, emptyList())
        val outro = BeatSection(250_501L, 288_500L, 128.3f, 0.43f, emptyList())
        val consensus = requireNotNull(AudioAnalysisEngine.selectTrackBpm(listOf(intro, core, outro), 138_480L))
        assertEquals(127.7f, consensus, 0.5f)

        val strongCore = BeatSection(138_480L, 180_480L, 126.0f, 0.80f, emptyList())
        assertEquals(126.0f, AudioAnalysisEngine.selectTrackBpm(listOf(intro, strongCore, outro), 138_480L)!!, 0.01f)
    }

    @Test fun timbreSeparatesWarmToneFromBrightBroadbandNoise() {
        val warm = AudioWindow(0L, FloatArray(16_000 * 4) { (sin(2 * PI * 300 * it / 16_000) * 0.4).toFloat() })
        val rng = java.util.Random(7)
        val noise = AudioWindow(0L, FloatArray(16_000 * 4) { ((rng.nextDouble() * 2.0 - 1.0) * 0.4).toFloat() })
        val warmTimbre = requireNotNull(BeatTracker.analyzeTimbre(warm))
        val noiseTimbre = requireNotNull(BeatTracker.analyzeTimbre(noise))
        assertTrue("warm centroid=${warmTimbre.centroid} noise=${noiseTimbre.centroid}",
            warmTimbre.centroid < noiseTimbre.centroid - 0.3f)
        assertTrue("warm flatness=${warmTimbre.flatness} noise=${noiseTimbre.flatness}",
            warmTimbre.flatness < noiseTimbre.flatness - 0.4f)
    }

    @Test fun selectTrackBpmPrefersStrongIntroOutroConsensusOverTwoThirdsCoreOutlier() {
        val intro = BeatSection(0L, 24_000L, 150.2f, 0.79f, emptyList())
        val core = BeatSection(72_192L, 105_280L, 99.4f, 0.84f, emptyList())
        val outro = BeatSection(112_400L, 150_400L, 150.4f, 0.85f, emptyList())
        val result = requireNotNull(AudioAnalysisEngine.selectTrackBpm(listOf(intro, core, outro), 72_192L))
        assertEquals(150.3f, result, 0.5f)
    }
}

package com.sona.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class MasterAudioEffectsTest {

    @Test
    fun bypassLeavesSignalUnchanged() {
        val processor = MasterAudioEffectsProcessor(48_000f)
        val left = FloatArray(128) { (it - 64) / 100f }
        val right = FloatArray(128) { (64 - it) / 100f }
        val origL = left.copyOf()
        val origR = right.copyOf()

        processor.processBlock(left, right, left.size)

        for (i in left.indices) {
            assertEquals(origL[i], left[i], 1e-6f)
            assertEquals(origR[i], right[i], 1e-6f)
        }
    }

    @Test
    fun eqBassBoostIncreasesLowFrequencyRms() {
        val sr = 48_000f
        val n = 4096
        val dry = FloatArray(n) { i -> 0.25f * sin(2.0 * PI * 60.0 * i / sr).toFloat() }
        val left = dry.copyOf()
        val right = dry.copyOf()

        val processor = MasterAudioEffectsProcessor(sr)
        processor.updateConfig(
            AudioEffectsConfig(
                eqEnabled = true,
                eqBandsDb = listOf(9f, 0f, 0f, 0f, 0f)
            )
        )
        processor.processBlock(left, right, n)

        val dryRms = rms(dry, n / 2, n)
        val wetRms = rms(left, n / 2, n)
        assertTrue("Expected boosted 60Hz RMS ($wetRms) > dry RMS ($dryRms) * 1.5", wetRms > dryRms * 1.5f)
    }

    @Test
    fun bassBoostKnobIncreases85HzEnergy() {
        val sr = 48_000f
        val n = 4096
        val dry = FloatArray(n) { i -> 0.25f * sin(2.0 * PI * 85.0 * i / sr).toFloat() }
        val left = dry.copyOf()
        val right = dry.copyOf()

        val processor = MasterAudioEffectsProcessor(sr)
        processor.updateConfig(AudioEffectsConfig(eqEnabled = true, bassBoostPercent = 100))
        processor.processBlock(left, right, n)

        assertTrue(rms(left, n / 2, n) > rms(dry, n / 2, n) * 1.4f)
    }

    @Test
    fun virtualizerWidensStereoDifference() {
        val processor = MasterAudioEffectsProcessor(48_000f)
        val left = floatArrayOf(0.5f, 0.2f, -0.3f, 0.4f)
        val right = floatArrayOf(0.1f, 0.6f, 0.1f, -0.2f)
        val origDiff = abs(left[0] - right[0])

        processor.updateConfig(AudioEffectsConfig(eqEnabled = true, virtualizerPercent = 100))
        processor.processBlock(left, right, left.size)

        val newDiff = abs(left[0] - right[0])
        assertTrue("Expected stereo difference $newDiff > $origDiff", newDiff > origDiff * 1.5f)
    }

    @Test
    fun forceMonoAveragesChannels() {
        val processor = MasterAudioEffectsProcessor(48_000f)
        val left = floatArrayOf(0.8f, -0.2f)
        val right = floatArrayOf(0.2f, 0.6f)

        processor.updateConfig(AudioEffectsConfig(forceMono = true))
        processor.processBlock(left, right, left.size)

        assertEquals(0.5f, left[0], 1e-5f)
        assertEquals(0.5f, right[0], 1e-5f)
        assertEquals(0.2f, left[1], 1e-5f)
        assertEquals(0.2f, right[1], 1e-5f)
    }

    @Test
    fun balanceAttenuatesOppositeChannel() {
        val processor = MasterAudioEffectsProcessor(48_000f)
        val left = floatArrayOf(0.6f, 0.6f)
        val right = floatArrayOf(0.6f, 0.6f)

        processor.updateConfig(AudioEffectsConfig(channelBalance = -1f))
        processor.processBlock(left, right, left.size)

        assertEquals(0.6f, left[0], 1e-5f)
        assertEquals(0.0f, right[0], 1e-5f)
    }

    private fun rms(samples: FloatArray, start: Int, end: Int): Float {
        var sum = 0.0
        for (i in start until end) sum += samples[i] * samples[i]
        return sqrt(sum / (end - start)).toFloat()
    }
}

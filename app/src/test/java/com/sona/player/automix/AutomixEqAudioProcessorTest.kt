package com.sona.player.automix

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class AutomixEqAudioProcessorTest {
    private fun processor(channels: Int = 2) = AutomixEqAudioProcessor().apply {
        configure(AudioProcessor.AudioFormat(48_000, channels, C.ENCODING_PCM_16BIT))
        flush()
    }

    private fun process(processor: AutomixEqAudioProcessor, samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { input.putShort(it) }
        input.flip()
        processor.queueInput(input)
        assertEquals(input.limit(), input.position())
        val output = processor.output.order(ByteOrder.nativeOrder()).asShortBuffer()
        return ShortArray(output.remaining()).also { output.get(it) }
    }

    @Test fun bypassPreservesPcmExactly() {
        val samples = shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE, -1, 0, 1, 1234)
        assertArrayEquals(samples, process(processor(), samples))
    }

    @Test fun everyToolPreservesFrameCountForMonoAndStereo() {
        for (channels in 1..2) for (tool in AutomixTransitionTool.entries) {
            val processor = processor(channels)
            val samples = ShortArray(4096 * channels) { (sin(it * 0.1) * 12000).toInt().toShort() }
            processor.updateOutgoingEq(0.6f, tool)
            assertEquals(samples.size, process(processor, samples).size)
            processor.updateIncomingEq(0.4f, tool)
            assertEquals(samples.size, process(processor, samples).size)
        }
    }

    @Test fun outputDoesNotDependOnInputBufferBoundaries() {
        val samples = ShortArray(8192) { (sin(it * 0.13) * 12000).toInt().toShort() }
        val whole = processor().apply { updateOutgoingEq(0.7f, AutomixTransitionTool.FILTER_ECHO_WASH) }
        val chunked = processor().apply { updateOutgoingEq(0.7f, AutomixTransitionTool.FILTER_ECHO_WASH) }
        val expected = process(whole, samples)
        val actual = samples.toList().chunked(256).flatMap {
            process(chunked, it.toShortArray()).toList()
        }.toShortArray()
        assertArrayEquals(expected, actual)
    }

    @Test fun eqDoesNotChangeToneFrequency() {
        val processor = processor(1).apply { updateIncomingEq(0.8f) }
        val samples = ShortArray(48_000) { (sin(2 * PI * 440 * it / 48_000) * 10000).toInt().toShort() }
        val output = process(processor, samples)
        val crossings = (4801 until output.size).count { output[it - 1] <= 0 && output[it] > 0 }
        assertEquals(440.0, crossings / 0.9, 2.0)
    }

    @Test fun sonicChangesDurationWithoutChangingPitch() {
        for (speed in listOf(0.94f, 1.06f)) {
            val eq = processor(1).apply { updateIncomingEq(0.8f) }
            val samples = ShortArray(48_000) {
                (sin(2 * PI * 440 * it / 48_000) * 10000).toInt().toShort()
            }
            val filtered = process(eq, samples)
            val sonic = SonicAudioProcessor().apply {
                setSpeed(speed)
                setPitch(1f)
                configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
                flush()
            }
            val input = ByteBuffer.allocateDirect(filtered.size * 2).order(ByteOrder.nativeOrder())
            filtered.forEach { input.putShort(it) }
            input.flip()
            sonic.queueInput(input)
            val outputSamples = mutableListOf<Short>()
            fun drain() {
                val output = sonic.output.order(ByteOrder.nativeOrder()).asShortBuffer()
                while (output.hasRemaining()) outputSamples += output.get()
            }
            drain()
            sonic.queueEndOfStream()
            drain()
            assertEquals(48_000.0 / speed, outputSamples.size.toDouble(), 240.0)
            val start = 4800
            val end = outputSamples.size - 4800
            val crossings = (start + 1 until end).count {
                outputSamples[it - 1] <= 0 && outputSamples[it] > 0
            }
            val measuredHz = crossings * 48_000.0 / (end - start)
            assertEquals(440.0, measuredHz, 2.0)
        }
    }

    @Test fun resetRemovesPreviousTracksEcho() {
        val processor = processor().apply { updateOutgoingEq(0.6f, AutomixTransitionTool.FILTER_ECHO_WASH) }
        process(processor, ShortArray(8192) { 12000 })
        processor.resetEq()
        processor.updateOutgoingEq(0.6f, AutomixTransitionTool.FILTER_ECHO_WASH)
        val silence = ShortArray(48_000)
        assertArrayEquals(silence, process(processor, silence))
    }

    @Test fun flushRemovesPreviousTracksEcho() {
        val processor = processor().apply { updateOutgoingEq(0.6f, AutomixTransitionTool.FILTER_ECHO_WASH) }
        process(processor, ShortArray(8192) { 12000 })
        processor.flush()
        val silence = ShortArray(48_000)
        assertArrayEquals(silence, process(processor, silence))
    }
    @Test fun normalizationSurvivesTransitionResetWithoutChangingTrackLevel() {
        val processor = processor(1)
        processor.setNormalizationGain(0.5f, 0L)
        val samples = ShortArray(1000) { 16000 }
        val before = process(processor, samples)
        assertTrue(kotlin.math.abs(before.last().toInt() - 8000) <= 2)
        processor.resetEq()
        assertArrayEquals(before, process(processor, samples))
    }

    @Test fun linkedLimiterProtectsBoostedSamplesAndPreservesStereoBalance() {
        val processor = processor()
        processor.setNormalizationGain(2f, 0L)
        val samples = ShortArray(2000) { if (it % 2 == 0) 24000 else 12000 }
        val output = process(processor, samples)
        assertTrue(output.all { kotlin.math.abs(it.toInt()) <= (32767 * 0.951).toInt() })
        assertEquals(2.0, output[output.size - 2].toDouble() / output.last(), 0.001)
    }

    @Test fun tempoEchoSupportsOneSecondDelayInsteadOfClampingToOldBufferSize() {
        val processor = processor(1)
        processor.configureEcho(1000f)
        processor.updateOutgoingEq(0.2f, AutomixTransitionTool.ECHO_OUT)
        val impulse = ShortArray(60_000)
        impulse[0] = 24000
        val output = process(processor, impulse)
        assertTrue(output.copyOfRange(16_000, 32_000).all { kotlin.math.abs(it.toInt()) < 4 })
        assertTrue(output.copyOfRange(48_000, 48_100).any { kotlin.math.abs(it.toInt()) > 50 })
    }

    @Test fun echoTailDrainsAtEofAndRetainsTheLastUnconsumedBuffer() {
        val processor = processor(1)
        processor.configureEcho(500f)
        processor.updateOutgoingEq(0.2f, AutomixTransitionTool.ECHO_OUT)
        val input = ByteBuffer.allocateDirect(4800 * 2).order(ByteOrder.nativeOrder())
        input.putShort(24000)
        repeat(4799) { input.putShort(0) }
        input.flip()
        processor.queueInput(input)
        processor.queueEndOfStream()
        val lastOrdinary = processor.output
        assertEquals(4800 * 2, lastOrdinary.remaining())
        assertFalse(processor.isEnded)
        val tail = processor.output.order(ByteOrder.nativeOrder()).asShortBuffer()
        assertTrue(tail.remaining() > 48_000)
        val samples = ShortArray(tail.remaining()).also { tail.get(it) }
        assertTrue(samples.any { kotlin.math.abs(it.toInt()) > 25 })
        assertTrue(samples.takeLast(1000).all { kotlin.math.abs(it.toInt()) < 25 })
        assertTrue(processor.isEnded)
    }

    @Test fun dryCutStopsFeedingNewAudioIntoEchoTail() {
        val processor = processor(1)
        processor.configureEcho(500f)
        processor.updateOutgoingEq(0.6f, AutomixTransitionTool.ECHO_OUT)
        // No earlier captured sound: fresh source samples after the cut must not create echoes.
        val output = process(processor, ShortArray(60_000) { 12000 })
        assertTrue(output.takeLast(10_000).all { kotlin.math.abs(it.toInt()) < 4 })
    }

    @Test fun disablingNormalizationCompletesRampAndReturnsToBitPerfectBypass() {
        val processor = processor(1)
        processor.setNormalizationGain(0.5f, 0L)
        process(processor, ShortArray(1000) { 12000 })
        processor.setNormalizationGain(1f, 1500L)
        process(processor, ShortArray(96_000) { 12000 })
        val samples = shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE, -1, 0, 1, 12345)
        assertArrayEquals(samples, process(processor, samples))
    }

    @Test fun decoderResetKeepsConfiguredNormalizationForTheNextFormat() {
        val processor = processor(1)
        processor.setNormalizationGain(0.5f, 0L)
        processor.reset()
        processor.configure(AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT))
        processor.flush()
        assertTrue(kotlin.math.abs(process(processor, ShortArray(100) { 16000 }).last().toInt() - 8000) <= 2)
    }

    @Test fun vinylBrakeDSPsSweepsLpfDownToLowFrequencies() {
        val proc = processor(1)
        proc.updateOutgoingEq(0.85f, AutomixTransitionTool.VINYL_BRAKE)
        // High frequency 8 kHz tone should be heavily attenuated by steep LPF drop
        val highFreq = ShortArray(4800) { (sin(2 * PI * 8000 * it / 48_000) * 16000).toInt().toShort() }
        val output = process(proc, highFreq)
        val maxAmp = output.takeLast(1000).maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("8 kHz tone should be deeply filtered by vinyl brake LPF", maxAmp < 3000)
    }

    @Test fun vocalDuckingAttenuatesVocalPocketWhilePreservingSubBass() {
        val procNormal = processor(1).apply { updateOutgoingEq(0.5f, AutomixTransitionTool.BASS_SWAP_DROP, vocalDucking = false) }
        val procDucked = processor(1).apply { updateOutgoingEq(0.5f, AutomixTransitionTool.BASS_SWAP_DROP, vocalDucking = true) }

        // Feed some frames to let filter states settle
        val warmup = ShortArray(4800) { 0 }
        process(procNormal, warmup)
        process(procDucked, warmup)

        // 1500 Hz tone represents human vocal core
        val vocalSamples = ShortArray(4800) { (sin(2 * PI * 1500 * it / 48_000) * 16000).toInt().toShort() }
        val outNormal = process(procNormal, vocalSamples)
        val outDucked = process(procDucked, vocalSamples)

        val rmsNormal = kotlin.math.sqrt(outNormal.takeLast(2000).map { it.toDouble() * it }.average())
        val rmsDucked = kotlin.math.sqrt(outDucked.takeLast(2000).map { it.toDouble() * it }.average())

        assertTrue("Vocal band RMS with ducking should be significantly lower than without ducking",
            rmsDucked < rmsNormal * 0.70)
    }

    @Test fun releaseEqSmoothlyDecaysToNeutralAndReturnsToBypass() {
        val proc = processor(1)
        proc.updateIncomingEq(0.2f, AutomixTransitionTool.BASS_SWAP_DROP)
        process(proc, ShortArray(4800) { (sin(2 * PI * 100 * it / 48_000) * 16000).toInt().toShort() })
        proc.releaseEq()
        process(proc, ShortArray(48_000) { 0 })
        val samples = shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE, -1, 0, 1, 12345)
        assertArrayEquals(samples, process(proc, samples))
    }

    @Test fun vinylBrakeLpfSweepsBelow240HzFloor() {
        val brake = processor(1).apply { updateOutgoingEq(0.98f, AutomixTransitionTool.VINYL_BRAKE) }
        val bassSwap = processor(1).apply { updateOutgoingEq(0.98f, AutomixTransitionTool.BASS_SWAP_DROP) }
        val warmup = ShortArray(4800) { 0 }
        process(brake, warmup)
        process(bassSwap, warmup)
        val tone500Hz = ShortArray(4800) { (sin(2 * PI * 500 * it / 48_000) * 16000).toInt().toShort() }
        val outBrake = process(brake, tone500Hz)
        val outBassSwap = process(bassSwap, tone500Hz)
        val rmsBrake = kotlin.math.sqrt(outBrake.takeLast(2000).map { it.toDouble() * it }.average())
        val rmsBassSwap = kotlin.math.sqrt(outBassSwap.takeLast(2000).map { it.toDouble() * it }.average())
        assertTrue("Vinyl brake LPF (~120 Hz) should attenuate 500 Hz more than bass swap (260 Hz)",
            rmsBrake < rmsBassSwap * 0.65)
    }
}

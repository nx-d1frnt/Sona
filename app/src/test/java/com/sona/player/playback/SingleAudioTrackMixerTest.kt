package com.sona.player.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import com.sona.player.automix.AutomixEqAudioProcessor
import com.sona.player.automix.AutomixTransitionTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@OptIn(UnstableApi::class)
class SingleAudioTrackMixerTest {

    private class NoOpAudioOutput : SingleAudioTrackMixer.AudioOutput {
        override fun play() = Unit
        override fun pause() = Unit
        override fun write(samples: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int = sizeInShorts
        override fun latencyUs(): Long = 0L
        override fun release() = Unit
    }

    private fun pcm16Buffer(samples: ShortArray): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder()).apply {
            samples.forEach { putShort(it) }
            flip()
        }

    private fun rawFormat(sampleRate: Int, channels: Int, encoding: Int = C.ENCODING_PCM_16BIT): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setSampleRate(sampleRate)
            .setChannelCount(channels)
            .setPcmEncoding(encoding)
            .build()

    private fun newTestMixer() = SingleAudioTrackMixer(
        outputFactory = { NoOpAudioOutput() },
        autoStartThread = false
    )

    @Test
    fun mixesTwoChannelsAndLimitsCombinedPeak() {
        val mixer = newTestMixer()
        val chA = mixer.createChannel("A")
        val chB = mixer.createChannel("B")

        val frames = 128
        val a = ShortArray(frames * 2) { 28_000 }
        val b = ShortArray(frames * 2) { 28_000 }
        assertEquals(frames, chA.writeFrames(a, 0, frames))
        assertEquals(frames, chB.writeFrames(b, 0, frames))
        chA.volume = 1f
        chB.volume = 1f
        chA.setPlaying(true)
        chB.setPlaying(true)

        val out = ShortArray(frames * 2)
        assertEquals(frames, mixer.mixBlock(out, frames))

        // Shared limiter keeps output capped around 0.95 * 32767 ≈ 31129 instead of clipping at 32767.
        val maxAbs = out.maxOf { abs(it.toInt()) }
        assertTrue("Expected limiter to engage below 32000, got $maxAbs", maxAbs in 30_000..31_500)
        assertEquals(0, chA.availableFrames())
        assertEquals(0, chB.availableFrames())
    }

    @Test
    fun gatedStartBeginsAtExactMixerFrame() {
        val mixer = newTestMixer()
        val chA = mixer.createChannel("A")
        val chB = mixer.createChannel("B")

        val totalFrames = 1024
        val bData = ShortArray(totalFrames * 2)
        for (i in 0 until totalFrames) {
            val v = (1000 + i).toShort()
            bData[i * 2] = v
            bData[i * 2 + 1] = v
        }
        chB.writeFrames(bData, 0, totalFrames)
        chA.setPlaying(true)
        chB.setPlaying(true)
        chB.armStartAtFrame(700L)

        val block1 = ShortArray(512 * 2)
        val block2 = ShortArray(512 * 2)
        mixer.mixBlock(block1, 512)
        mixer.mixBlock(block2, 512)

        assertTrue("Block 1 must remain silent before gate", block1.all { it == 0.toShort() })
        assertEquals(totalFrames, chB.availableFrames() + (1024 - 700))

        // Frames 512..699 (indices 0..187 of block2) must be silent.
        for (i in 0 until (700 - 512)) {
            assertEquals("Expected silence at frame ${512 + i}", 0.toShort(), block2[i * 2])
        }
        // Frame 700 (index 188 of block2) must carry channel B's very first sample (1000, ±1 for float round-trip).
        val firstL = block2[(700 - 512) * 2].toInt()
        assertTrue("Expected ~1000 at frame 700, got $firstL", abs(firstL - 1000) <= 2)
        assertTrue("Gate should clear after opening", chB.isGateOpen())
    }

    @Test
    fun holdingGateAtMaxValuePrimesBufferWithoutAdvancingClock() {
        val mixer = newTestMixer()
        val chA = mixer.createChannel("A")
        val chB = mixer.createChannel("B")

        val frames = 512
        val bData = ShortArray(frames * 2) { 4000 }
        chB.writeFrames(bData, 0, frames)
        chA.setPlaying(true)
        chB.setPlaying(true)
        chB.armStartAtFrame(Long.MAX_VALUE)

        val block1 = ShortArray(frames * 2)
        mixer.mixBlock(block1, frames)
        assertTrue("Held gate must stay silent", block1.all { it == 0.toShort() })
        assertEquals("Held gate must keep buffered frames intact", frames, chB.availableFrames())
        assertEquals("Held gate must not advance playedMediaUs", 0.0, chB.playedMediaUs, 0.0)
        assertFalse("Held gate must report closed", chB.isGateOpen())

        // Re-arm to exact frame right at block2 start.
        chB.armStartAtFrame(mixer.currentFrame)
        val block2 = ShortArray(frames * 2)
        mixer.mixBlock(block2, frames)
        assertTrue("Re-armed gate should emit primed audio immediately", abs(block2[0].toInt() - 4000) <= 2)
        assertEquals(0, chB.availableFrames())
        assertTrue("Gate should clear after opening", chB.isGateOpen())
    }

    @Test
    fun midStreamTempoChangesDoNotEndOrResetEq() {
        val mixer = newTestMixer()
        val ch = mixer.createChannel("A")
        val eq = AutomixEqAudioProcessor()
        val sink = MixerDeckAudioSink(ch, eq, mixer)

        sink.configure(rawFormat(48_000, 2), 0, null)
        eq.updateOutgoingEq(0.5f, AutomixTransitionTool.FILTER_ECHO_WASH)

        val chunk = ShortArray(2048 * 2) { if (it % 2 == 0) 8000 else -8000 }
        val speeds = listOf(1.00f, 1.02f, 1.04f, 1.06f, 1.03f, 1.00f)
        var ptsUs = 0L
        var totalFramesWritten = 0
        for (speed in speeds) {
            sink.setPlaybackParameters(PlaybackParameters(speed, 1f))
            assertTrue(sink.handleBuffer(pcm16Buffer(chunk), ptsUs, 1))
            assertFalse("Tempo change must never mark sink ended", sink.isEnded())
            totalFramesWritten += ch.availableFrames()
            // Drain ring buffer between steps so backpressure never blocks the test.
            val drain = ShortArray(ch.availableFrames() * 2)
            ch.readFrames(drain, 0, ch.availableFrames())
            ptsUs += 42_666L
        }
        assertTrue("Expected continuous output frames across tempo changes", totalFramesWritten > 8000)
    }

    @Test
    fun resamples44100MonoTo48000StereoAndAdvancesPosition() {
        val mixer = newTestMixer()
        val ch = mixer.createChannel("A")
        val eq = AutomixEqAudioProcessor()
        val sink = MixerDeckAudioSink(ch, eq, mixer)

        sink.configure(rawFormat(44_100, 1), 0, null)
        val inputFrames = 4410 // 100 ms at 44.1 kHz
        val mono = ShortArray(inputFrames) { 5000 }
        assertTrue(sink.handleBuffer(pcm16Buffer(mono), 1_000_000L, 1))
        val produced = ch.availableFrames()
        assertTrue("Expected ~4800 frames at 48 kHz, got $produced", produced in 4000..5200)

        ch.setPlaying(true)
        val posBefore = sink.getCurrentPositionUs(false)
        assertEquals(1_000_000L, posBefore)
        val out = ShortArray(512 * 2)
        mixer.mixBlock(out, 512)
        val posAfter = sink.getCurrentPositionUs(false)
        assertTrue("Expected position to advance monotonically ($posBefore -> $posAfter)", posAfter > posBefore)
    }

    @Test
    fun playToEndOfStreamDrainsEchoTailBeforeEnding() {
        val mixer = newTestMixer()
        val ch = mixer.createChannel("A")
        val eq = AutomixEqAudioProcessor()
        val sink = MixerDeckAudioSink(ch, eq, mixer)

        sink.configure(rawFormat(48_000, 2), 0, null)
        eq.configureEcho(250f)
        eq.updateOutgoingEq(0.5f, AutomixTransitionTool.ECHO_OUT)

        val signal = ShortArray(4800 * 2) { 10_000 }
        assertTrue(sink.handleBuffer(pcm16Buffer(signal), 0L, 1))
        // Drain initial buffer so we observe the EOS echo tail specifically.
        val drain = ShortArray(ch.availableFrames() * 2)
        ch.readFrames(drain, 0, ch.availableFrames())

        sink.playToEndOfStream()
        assertTrue("Echo tail should have queued frames after EOS", ch.availableFrames() > 0)
        assertFalse("Sink must not report ended while echo tail remains buffered", sink.isEnded())

        var totalTailFrames = 0
        var iterations = 0
        while (!sink.isEnded() && iterations++ < 20) {
            val avail = ch.availableFrames()
            if (avail > 0) {
                val extra = ShortArray(avail * 2)
                totalTailFrames += ch.readFrames(extra, 0, avail)
            }
            sink.playToEndOfStream()
        }
        assertTrue("Expected full echo tail (> 4800 frames), got $totalTailFrames", totalTailFrames > 4800)
        assertTrue("Sink must report ended once ring buffer and echo tail drain", sink.isEnded())
    }
}

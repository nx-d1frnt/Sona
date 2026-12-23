package com.sona.player.playback

import android.media.AudioDeviceInfo
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import com.sona.player.automix.AutomixEqAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Custom [AudioSink] that routes an ExoPlayer deck into a shared [SingleAudioTrackMixer] channel.
 * Tempo/pitch changes update [SonicAudioProcessor] safely on the audio thread without sending EOS
 * or resetting [AutomixEqAudioProcessor], preventing parameter-drain skips.
 */
@OptIn(UnstableApi::class)
class MixerDeckAudioSink(
    private val channel: SingleAudioTrackMixer.DeckChannel,
    private val eqProcessor: AutomixEqAudioProcessor,
    private val mixer: SingleAudioTrackMixer
) : AudioSink {

    private var listener: AudioSink.Listener? = null
    private var audioAttributes: AudioAttributes = AudioAttributes.DEFAULT
    private var skipSilenceEnabled: Boolean = false
    private var playbackParameters: PlaybackParameters = PlaybackParameters.DEFAULT

    private var inputSampleRate = SingleAudioTrackMixer.SAMPLE_RATE
    private var inputChannelCount = SingleAudioTrackMixer.CHANNEL_COUNT
    private var inputPcmEncoding = C.ENCODING_PCM_16BIT

    private val sonic = SonicAudioProcessor()
    private val silenceSkipper = SilenceSkippingAudioProcessor()
    private var appliedSpeed = 1f
    private var appliedPitch = 1f
    private var sonicActive = false
    private var pendingSonicUpdate = false

    private var configured = false
    private var inputEnded = false
    private var hasStartMediaTime = false
    private var startMediaTimeUs = C.TIME_UNSET

    private var stereoBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private var transferShorts = ShortArray(4096)

    private var pendingOutputShorts = ShortArray(0)
    private var pendingOutputOffsetShorts = 0
    private var pendingOutputFrames = 0

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) return AudioSink.SINK_FORMAT_UNSUPPORTED
        if (format.channelCount !in 1..2 || format.sampleRate <= 0) return AudioSink.SINK_FORMAT_UNSUPPORTED
        return if (format.pcmEncoding == C.ENCODING_PCM_16BIT || format.pcmEncoding == C.ENCODING_PCM_FLOAT) {
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        } else {
            AudioSink.SINK_FORMAT_UNSUPPORTED
        }
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        if (!hasStartMediaTime || startMediaTimeUs == C.TIME_UNSET) {
            return AudioSink.CURRENT_POSITION_NOT_SET
        }
        val latency = if (channel.playing) mixer.outputLatencyUs else 0L
        return (startMediaTimeUs + channel.playedMediaUs.toLong() - latency).coerceAtLeast(startMediaTimeUs)
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        if (getFormatSupport(inputFormat) == AudioSink.SINK_FORMAT_UNSUPPORTED) {
            throw AudioSink.ConfigurationException("Unsupported format: $inputFormat", inputFormat)
        }
        inputSampleRate = inputFormat.sampleRate
        inputChannelCount = inputFormat.channelCount
        inputPcmEncoding = inputFormat.pcmEncoding

        appliedSpeed = playbackParameters.speed
        appliedPitch = playbackParameters.pitch
        pendingSonicUpdate = false
        configureSonic()

        silenceSkipper.setEnabled(skipSilenceEnabled)
        silenceSkipper.configure(
            AudioProcessor.AudioFormat(
                inputSampleRate,
                SingleAudioTrackMixer.CHANNEL_COUNT,
                C.ENCODING_PCM_16BIT
            )
        )
        silenceSkipper.flush()

        eqProcessor.configure(
            AudioProcessor.AudioFormat(
                SingleAudioTrackMixer.SAMPLE_RATE,
                SingleAudioTrackMixer.CHANNEL_COUNT,
                C.ENCODING_PCM_16BIT
            )
        )
        eqProcessor.flush()
        configured = true
    }

    private fun shouldUseSonic(): Boolean =
        inputSampleRate != SingleAudioTrackMixer.SAMPLE_RATE ||
            abs(appliedSpeed - 1f) >= 0.001f ||
            abs(appliedPitch - 1f) >= 0.001f

    private fun configureSonic() {
        sonicActive = shouldUseSonic()
        sonic.setSpeed(appliedSpeed)
        sonic.setPitch(appliedPitch)
        sonic.setOutputSampleRateHz(SingleAudioTrackMixer.SAMPLE_RATE)
        sonic.configure(
            AudioProcessor.AudioFormat(
                inputSampleRate,
                SingleAudioTrackMixer.CHANNEL_COUNT,
                C.ENCODING_PCM_16BIT
            )
        )
        sonic.flush()
    }

    override fun play() {
        channel.setPlaying(true)
    }

    override fun handleDiscontinuity() {
        hasStartMediaTime = false
        startMediaTimeUs = C.TIME_UNSET
        channel.resetClock()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!configured) return false
        if (!flushPendingOutput()) return false

        val remainingBytes = buffer.remaining()
        if (remainingBytes == 0) return true

        val bytesPerSample = if (inputPcmEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val inFrames = remainingBytes / (bytesPerSample * inputChannelCount)
        if (inFrames <= 0) {
            buffer.position(buffer.limit())
            return true
        }

        val speedForEstimate = playbackParameters.speed.takeIf { it.isFinite() && it >= 0.5f } ?: 1f
        val estimatedOutFrames =
            ((inFrames.toDouble() * SingleAudioTrackMixer.SAMPLE_RATE / inputSampleRate) / speedForEstimate).toInt() + 1024
        if (channel.freeFrames() < estimatedOutFrames && channel.availableFrames() > 0) {
            return false
        }

        if (!hasStartMediaTime) {
            startMediaTimeUs = presentationTimeUs
            hasStartMediaTime = true
        }

        if (pendingSonicUpdate) {
            pendingSonicUpdate = false
            // Drain any already-processed output without sending EOS or resetting EQ state.
            if (sonicActive) {
                drainSonicIntoEq()
            }
            appliedSpeed = playbackParameters.speed
            appliedPitch = playbackParameters.pitch
            configureSonic()
        }

        val stereoInput = normalizeToStereoPcm16(buffer, inFrames)
        if (skipSilenceEnabled) {
            silenceSkipper.queueInput(stereoInput)
            drainSilenceSkipper()
        } else if (sonicActive) {
            sonic.queueInput(stereoInput)
            drainSonicIntoEq()
        } else {
            eqProcessor.queueInput(stereoInput)
            drainEqToChannel()
        }

        buffer.position(buffer.limit())
        return true
    }

    private fun drainSilenceSkipper() {
        while (true) {
            val out = silenceSkipper.output
            if (!out.hasRemaining()) break
            if (sonicActive) {
                sonic.queueInput(out)
                drainSonicIntoEq()
            } else {
                eqProcessor.queueInput(out)
                drainEqToChannel()
            }
        }
    }

    private fun normalizeToStereoPcm16(src: ByteBuffer, inFrames: Int): ByteBuffer {
        val neededBytes = inFrames * SingleAudioTrackMixer.CHANNEL_COUNT * 2
        if (stereoBuffer.capacity() < neededBytes) {
            stereoBuffer = ByteBuffer.allocateDirect(neededBytes).order(ByteOrder.nativeOrder())
        }
        stereoBuffer.clear()
        val prevOrder = src.order()
        src.order(ByteOrder.nativeOrder())
        try {
            if (inputPcmEncoding == C.ENCODING_PCM_16BIT) {
                if (inputChannelCount == 2) {
                    val savedLimit = src.limit()
                    src.limit(src.position() + inFrames * 4)
                    stereoBuffer.put(src)
                    src.limit(savedLimit)
                } else {
                    for (i in 0 until inFrames) {
                        val s = src.short
                        stereoBuffer.putShort(s)
                        stereoBuffer.putShort(s)
                    }
                }
            } else {
                for (i in 0 until inFrames) {
                    val l = (src.float.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    val r = if (inputChannelCount == 2) {
                        (src.float.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    } else l
                    stereoBuffer.putShort(l)
                    stereoBuffer.putShort(r)
                }
            }
        } finally {
            src.order(prevOrder)
        }
        stereoBuffer.flip()
        return stereoBuffer
    }

    private fun drainSonicIntoEq() {
        while (true) {
            val out = sonic.output
            if (!out.hasRemaining()) break
            eqProcessor.queueInput(out)
            drainEqToChannel()
        }
    }

    private fun drainEqToChannel() {
        while (true) {
            val out = eqProcessor.output
            if (!out.hasRemaining()) break
            enqueueOutputBuffer(out)
        }
    }

    private fun enqueueOutputBuffer(out: ByteBuffer) {
        val shorts = out.order(ByteOrder.nativeOrder()).asShortBuffer()
        val frames = shorts.remaining() / SingleAudioTrackMixer.CHANNEL_COUNT
        if (frames <= 0) {
            out.position(out.limit())
            return
        }
        val sampleCount = frames * SingleAudioTrackMixer.CHANNEL_COUNT
        if (transferShorts.size < sampleCount) {
            transferShorts = ShortArray(sampleCount)
        }
        shorts.get(transferShorts, 0, sampleCount)
        out.position(out.limit())

        val writtenFrames = if (pendingOutputFrames == 0) {
            channel.writeFrames(transferShorts, 0, frames)
        } else 0

        val remainingFrames = frames - writtenFrames
        if (remainingFrames > 0) {
            appendPendingFrames(transferShorts, writtenFrames * SingleAudioTrackMixer.CHANNEL_COUNT, remainingFrames)
        }
    }

    private fun appendPendingFrames(src: ShortArray, srcOffsetShorts: Int, frames: Int) {
        val neededShorts = (pendingOutputFrames + frames) * SingleAudioTrackMixer.CHANNEL_COUNT
        if (pendingOutputOffsetShorts + neededShorts > pendingOutputShorts.size) {
            val grown = ShortArray(maxOf(neededShorts, pendingOutputShorts.size * 2, 4096))
            if (pendingOutputFrames > 0) {
                System.arraycopy(
                    pendingOutputShorts,
                    pendingOutputOffsetShorts,
                    grown,
                    0,
                    pendingOutputFrames * SingleAudioTrackMixer.CHANNEL_COUNT
                )
            }
            pendingOutputShorts = grown
            pendingOutputOffsetShorts = 0
        }
        System.arraycopy(
            src,
            srcOffsetShorts,
            pendingOutputShorts,
            pendingOutputOffsetShorts + pendingOutputFrames * SingleAudioTrackMixer.CHANNEL_COUNT,
            frames * SingleAudioTrackMixer.CHANNEL_COUNT
        )
        pendingOutputFrames += frames
    }

    private fun flushPendingOutput(): Boolean {
        if (pendingOutputFrames <= 0) return true
        val written = channel.writeFrames(pendingOutputShorts, pendingOutputOffsetShorts, pendingOutputFrames)
        pendingOutputOffsetShorts += written * SingleAudioTrackMixer.CHANNEL_COUNT
        pendingOutputFrames -= written
        if (pendingOutputFrames == 0) pendingOutputOffsetShorts = 0
        return pendingOutputFrames == 0
    }

    override fun playToEndOfStream() {
        if (!configured) return
        if (!inputEnded) {
            inputEnded = true
            if (skipSilenceEnabled) {
                silenceSkipper.queueEndOfStream()
                drainSilenceSkipper()
            }
            if (sonicActive) {
                sonic.queueEndOfStream()
                drainSonicIntoEq()
            }
            eqProcessor.queueEndOfStream()
        }
        flushPendingOutput()
        if (pendingOutputFrames == 0) {
            drainEqToChannel()
        }
    }

    override fun isEnded(): Boolean = inputEnded && !hasPendingData()

    override fun hasPendingData(): Boolean =
        channel.availableFrames() > 0 || pendingOutputFrames > 0 || !eqProcessor.isEnded()

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        val speed = playbackParameters.speed.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1f
        val pitch = playbackParameters.pitch.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1f
        val safe = PlaybackParameters(speed, pitch)
        this.playbackParameters = safe
        channel.speed = speed
        if (abs(speed - appliedSpeed) >= 0.001f || abs(pitch - appliedPitch) >= 0.001f) {
            pendingSonicUpdate = true
        }
    }

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        this.skipSilenceEnabled = skipSilenceEnabled
        silenceSkipper.setEnabled(skipSilenceEnabled)
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilenceEnabled

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
    }

    override fun getAudioAttributes(): AudioAttributes = audioAttributes

    override fun setAudioSessionId(audioSessionId: Int) = Unit

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = Unit

    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) = Unit

    override fun enableTunnelingV21() = Unit

    override fun disableTunneling() = Unit

    override fun setVolume(volume: Float) {
        channel.volume = volume.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
    }

    override fun pause() {
        channel.setPlaying(false)
    }

    override fun flush() {
        channel.clear()
        pendingOutputFrames = 0
        pendingOutputOffsetShorts = 0
        pendingSonicUpdate = false
        inputEnded = false
        hasStartMediaTime = false
        startMediaTimeUs = C.TIME_UNSET
        if (configured) {
            appliedSpeed = playbackParameters.speed
            appliedPitch = playbackParameters.pitch
            configureSonic()
        } else {
            sonic.flush()
        }
        silenceSkipper.flush()
        eqProcessor.flush()
    }

    override fun reset() {
        flush()
        silenceSkipper.reset()
        sonic.reset()
        eqProcessor.reset()
        channel.setPlaying(false)
        configured = false
    }

    override fun release() {
        reset()
    }
}

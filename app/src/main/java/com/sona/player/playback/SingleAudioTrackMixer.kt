package com.sona.player.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * Single 48 kHz stereo PCM mixer outputting through one shared [AudioTrack].
 * Two [DeckChannel]s write decoded/processed PCM frames into lock-protected ring buffers;
 * the mixer sums them sample-accurately with a shared stereo-linked master limiter.
 */
class SingleAudioTrackMixer(
    private val outputFactory: () -> AudioOutput = { AndroidAudioTrackOutput() },
    private val autoStartThread: Boolean = true
) {
    companion object {
        const val SAMPLE_RATE = 48_000
        const val CHANNEL_COUNT = 2
        const val MIX_BLOCK_FRAMES = 512 // ~10.67 ms at 48 kHz
        const val RING_CAPACITY_FRAMES = 24_576 // ~512 ms at 48 kHz
        private const val TAG = "SonaAudioMixer"
        private const val LIMITER_THRESHOLD = 0.95f
        private const val MAX_REPORTED_LATENCY_US = 150_000L
    }

    interface AudioOutput {
        val audioSessionId: Int get() = 0
        fun play()
        fun pause()
        fun write(samples: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int
        fun latencyUs(): Long
        fun release()
    }

    private class AndroidAudioTrackOutput : AudioOutput {
        private val minBufferBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(MIX_BLOCK_FRAMES * CHANNEL_COUNT * 2)

        private val bufferBytes = max(minBufferBytes * 2, MIX_BLOCK_FRAMES * CHANNEL_COUNT * 2 * 4)
        private val bufferFrames = bufferBytes / (CHANNEL_COUNT * 2)

        private val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        private val timestamp = AudioTimestamp()
        private var writtenFrames = 0L

        override val audioSessionId: Int
            get() = if (track.state == AudioTrack.STATE_INITIALIZED) track.audioSessionId else 0

        override fun play() {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING && track.state == AudioTrack.STATE_INITIALIZED) {
                track.play()
            }
        }

        override fun pause() {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING && track.state == AudioTrack.STATE_INITIALIZED) {
                track.pause()
            }
        }

        override fun write(samples: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int {
            val written = track.write(samples, offsetInShorts, sizeInShorts, AudioTrack.WRITE_BLOCKING)
            if (written > 0) writtenFrames += written / CHANNEL_COUNT
            return written
        }

        override fun latencyUs(): Long {
            if (track.state != AudioTrack.STATE_INITIALIZED) return 0L
            val estimatedFrames = if (track.getTimestamp(timestamp)) {
                (writtenFrames - timestamp.framePosition).coerceAtLeast(0L)
            } else {
                bufferFrames.toLong()
            }
            return (estimatedFrames * 1_000_000L / SAMPLE_RATE).coerceIn(0L, MAX_REPORTED_LATENCY_US)
        }

        override fun release() {
            try {
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.pause()
                    track.flush()
                }
            } finally {
                track.release()
            }
        }
    }

    class DeckChannel internal constructor(
        val name: String,
        private val mixer: SingleAudioTrackMixer
    ) {
        private val lock = Any()
        private val buffer = ShortArray(RING_CAPACITY_FRAMES * CHANNEL_COUNT)
        private var readPos = 0 // in frames
        private var writePos = 0 // in frames
        private var countFrames = 0
        private var playedMediaUsValue = 0.0

        @Volatile
        var playing: Boolean = false
            private set

        @Volatile
        var volume: Float = 1f

        @Volatile
        var speed: Float = 1f

        @Volatile
        var startGateFrame: Long = -1L

        val playedMediaUs: Double
            get() = synchronized(lock) { playedMediaUsValue }

        fun availableFrames(): Int = synchronized(lock) { countFrames }

        fun freeFrames(): Int = synchronized(lock) { RING_CAPACITY_FRAMES - countFrames }

        fun writeFrames(src: ShortArray, srcOffsetShorts: Int, frameCount: Int): Int {
            if (frameCount <= 0) return 0
            synchronized(lock) {
                val framesToWrite = minOf(frameCount, RING_CAPACITY_FRAMES - countFrames)
                if (framesToWrite <= 0) return 0
                val firstPart = minOf(framesToWrite, RING_CAPACITY_FRAMES - writePos)
                System.arraycopy(
                    src, srcOffsetShorts,
                    buffer, writePos * CHANNEL_COUNT,
                    firstPart * CHANNEL_COUNT
                )
                val secondPart = framesToWrite - firstPart
                if (secondPart > 0) {
                    System.arraycopy(
                        src, srcOffsetShorts + firstPart * CHANNEL_COUNT,
                        buffer, 0,
                        secondPart * CHANNEL_COUNT
                    )
                }
                writePos = (writePos + framesToWrite) % RING_CAPACITY_FRAMES
                countFrames += framesToWrite
                return framesToWrite
            }
        }

        fun readFrames(dst: ShortArray, dstOffsetShorts: Int, frameCount: Int): Int {
            if (frameCount <= 0) return 0
            synchronized(lock) {
                val framesToRead = minOf(frameCount, countFrames)
                if (framesToRead <= 0) return 0
                val firstPart = minOf(framesToRead, RING_CAPACITY_FRAMES - readPos)
                System.arraycopy(
                    buffer, readPos * CHANNEL_COUNT,
                    dst, dstOffsetShorts,
                    firstPart * CHANNEL_COUNT
                )
                val secondPart = framesToRead - firstPart
                if (secondPart > 0) {
                    System.arraycopy(
                        buffer, 0,
                        dst, dstOffsetShorts + firstPart * CHANNEL_COUNT,
                        secondPart * CHANNEL_COUNT
                    )
                }
                readPos = (readPos + framesToRead) % RING_CAPACITY_FRAMES
                countFrames -= framesToRead
                return framesToRead
            }
        }

        internal fun addPlayedFrames(frames: Int, currentSpeed: Float) {
            if (frames <= 0) return
            val safeSpeed = currentSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
            synchronized(lock) {
                playedMediaUsValue += frames * (1_000_000.0 * safeSpeed / SAMPLE_RATE)
            }
        }

        fun resetClock() {
            synchronized(lock) { playedMediaUsValue = 0.0 }
        }

        fun setPlaying(isPlaying: Boolean) {
            playing = isPlaying
            if (isPlaying) mixer.wakeMixer()
        }

        fun armStartAtFrame(targetFrame: Long) {
            startGateFrame = targetFrame
        }

        fun clearStartGate() {
            startGateFrame = -1L
        }

        fun isGateOpen(): Boolean {
            val gate = startGateFrame
            return gate < 0L || mixer.currentFrame >= gate
        }

        fun clear() {
            synchronized(lock) {
                readPos = 0
                writePos = 0
                countFrames = 0
                playedMediaUsValue = 0.0
            }
            startGateFrame = -1L
        }
    }

    private val channels = ArrayList<DeckChannel>(2)
    private val stateLock = Object()

    @Volatile
    private var mixerFrameCount = 0L

    @Volatile
    private var released = false

    @Volatile
    private var activeOutput: AudioOutput? = null

    val audioSessionId: Int
        get() = activeOutput?.audioSessionId ?: 0

    private var mixerThread: Thread? = null

    private var mixL = FloatArray(MIX_BLOCK_FRAMES)
    private var mixR = FloatArray(MIX_BLOCK_FRAMES)
    private var scratchShorts = ShortArray(MIX_BLOCK_FRAMES * CHANNEL_COUNT)
    private var limiterGain = 1f
    private val limiterRelease = (1.0 - exp(-1.0 / (SAMPLE_RATE * 0.12))).toFloat()
    val masterEffects = MasterAudioEffectsProcessor(SAMPLE_RATE.toFloat())

    val currentFrame: Long
        get() = mixerFrameCount

    val outputLatencyUs: Long
        get() = activeOutput?.latencyUs() ?: 0L

    fun createChannel(name: String): DeckChannel = synchronized(stateLock) {
        check(channels.size < 2) { "SingleAudioTrackMixer supports at most 2 channels" }
        DeckChannel(name, this).also { channels.add(it) }
    }

    /**
     * Mixes one deterministic block of [blockFrames] interleaved stereo 16-bit PCM frames
     * across all playing channels, honoring sample-accurate [DeckChannel.startGateFrame].
     */
    fun mixBlock(outShorts: ShortArray, blockFrames: Int): Int {
        if (blockFrames <= 0) return 0
        if (mixL.size < blockFrames) {
            mixL = FloatArray(blockFrames)
            mixR = FloatArray(blockFrames)
            scratchShorts = ShortArray(blockFrames * CHANNEL_COUNT)
        } else {
            mixL.fill(0f, 0, blockFrames)
            mixR.fill(0f, 0, blockFrames)
        }

        val blockStart = mixerFrameCount
        val blockEnd = blockStart + blockFrames

        for (c in channels.indices) {
            val ch = channels[c]
            if (!ch.playing) continue

            val gate = ch.startGateFrame
            val offset: Int
            val framesToRead: Int
            if (gate >= 0L) {
                when {
                    blockEnd <= gate -> continue
                    blockStart < gate -> {
                        offset = (gate - blockStart).toInt()
                        framesToRead = blockFrames - offset
                        ch.startGateFrame = -1L
                    }
                    else -> {
                        offset = 0
                        framesToRead = blockFrames
                        ch.startGateFrame = -1L
                    }
                }
            } else {
                offset = 0
                framesToRead = blockFrames
            }

            val consumed = ch.readFrames(scratchShorts, 0, framesToRead)
            if (consumed > 0) {
                val vol = ch.volume.takeIf { it.isFinite() }?.coerceIn(0f, 2f) ?: 1f
                val scale = vol * (1f / 32768f)
                var s = 0
                for (i in 0 until consumed) {
                    mixL[offset + i] += scratchShorts[s] * scale
                    mixR[offset + i] += scratchShorts[s + 1] * scale
                    s += 2
                }
                ch.addPlayedFrames(consumed, ch.speed)
            }
        }

        masterEffects.processBlock(mixL, mixR, blockFrames)

        var o = 0
        for (i in 0 until blockFrames) {
            val l = mixL[i]
            val r = mixR[i]
            val peak = max(abs(l), abs(r))
            val allowed = if (peak > LIMITER_THRESHOLD) LIMITER_THRESHOLD / peak else 1f
            limiterGain = if (allowed < limiterGain) {
                allowed
            } else if (allowed - limiterGain < 0.001f) {
                allowed
            } else {
                limiterGain + (allowed - limiterGain) * limiterRelease
            }
            outShorts[o] = (l * limiterGain * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            outShorts[o + 1] = (r * limiterGain * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            o += 2
        }

        mixerFrameCount = blockEnd
        return blockFrames
    }

    private fun wakeMixer() {
        if (!autoStartThread) return
        synchronized(stateLock) {
            if (released) return
            if (mixerThread == null) {
                mixerThread = Thread(::runMixerLoop, TAG).apply {
                    isDaemon = true
                    start()
                }
            }
            stateLock.notifyAll()
        }
    }

    private fun anyChannelPlaying(): Boolean {
        for (i in channels.indices) {
            if (channels[i].playing) return true
        }
        return false
    }

    private fun runMixerLoop() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Throwable) {
            // Non-Android / restricted environments may reject priority changes.
        }
        val pcmBuf = ShortArray(MIX_BLOCK_FRAMES * CHANNEL_COUNT)
        var output: AudioOutput? = null

        try {
            while (!released) {
                if (!anyChannelPlaying()) {
                    try {
                        output?.pause()
                    } catch (e: Throwable) {
                        Log.w(TAG, "Failed pausing AudioOutput", e)
                    }
                    synchronized(stateLock) {
                        while (!released && !anyChannelPlaying()) {
                            stateLock.wait()
                        }
                    }
                    continue
                }

                val currentOutput = output ?: try {
                    outputFactory().also {
                        output = it
                        activeOutput = it
                    }
                } catch (e: Throwable) {
                    Log.e(TAG, "Failed creating AudioOutput", e)
                    Thread.sleep(50L)
                    continue
                }

                try {
                    currentOutput.play()
                    mixBlock(pcmBuf, MIX_BLOCK_FRAMES)
                    val written = currentOutput.write(pcmBuf, 0, pcmBuf.size)
                    if (written < 0) {
                        Log.w(TAG, "AudioOutput.write returned $written; recreating output")
                        activeOutput = null
                        try {
                            currentOutput.release()
                        } catch (_: Throwable) {
                        }
                        output = null
                    }
                } catch (e: Throwable) {
                    Log.e(TAG, "Mixer write error; recreating AudioOutput", e)
                    activeOutput = null
                    try {
                        currentOutput.release()
                    } catch (_: Throwable) {
                    }
                    output = null
                }
            }
        } finally {
            activeOutput = null
            try {
                output?.release()
            } catch (_: Throwable) {
            }
        }
    }

    fun release() {
        val thread: Thread?
        synchronized(stateLock) {
            released = true
            thread = mixerThread
            mixerThread = null
            stateLock.notifyAll()
        }
        thread?.join(500L)
    }
}

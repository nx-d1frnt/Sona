package com.sona.player.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class EqPreset(val gainsDb: FloatArray) {
    FLAT(floatArrayOf(0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST(floatArrayOf(6f, 3f, 0f, 0f, 1f)),
    VOCAL(floatArrayOf(-2f, 1f, 4f, 3f, 0f)),
    ROCK(floatArrayOf(4f, 2f, -1f, 2f, 4f)),
    POP(floatArrayOf(2f, 3f, 1f, 2f, 3f)),
    ELECTRONIC(floatArrayOf(5f, 2f, -1f, 2f, 5f)),
    JAZZ(floatArrayOf(3f, 2f, -1f, 2f, 2f)),
    CLASSICAL(floatArrayOf(4f, 2f, 0f, 2f, 4f)),
    CUSTOM(floatArrayOf(0f, 0f, 0f, 0f, 0f));

    companion object {
        val BAND_FREQUENCIES_HZ = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
        val BAND_LABELS = arrayOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")
        const val MIN_DB = -12f
        const val MAX_DB = 12f
    }
}

data class AudioEffectsConfig(
    val eqEnabled: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val bassBoostPercent: Int = 0,
    val virtualizerPercent: Int = 0,
    val channelBalance: Float = 0f,
    val forceMono: Boolean = false
) {
    val sanitizedBands: FloatArray
        get() = FloatArray(5) { idx ->
            eqBandsDb.getOrElse(idx) { 0f }.takeIf { it.isFinite() }?.coerceIn(EqPreset.MIN_DB, EqPreset.MAX_DB) ?: 0f
        }
}

/**
 * Allocation-free stereo master DSP stage run inside [SingleAudioTrackMixer.mixBlock]:
 * 5-band biquad EQ, bass-boost low shelf, mid/side stereo virtualizer, mono downmix, and L/R balance.
 */
class MasterAudioEffectsProcessor(private val sampleRate: Float = SingleAudioTrackMixer.SAMPLE_RATE.toFloat()) {

    private class StereoBiquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        private var z1L = 0f; private var z2L = 0f
        private var z1R = 0f; private var z2R = 0f
        var active = false

        fun setUnity() {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
            active = false
        }

        fun setLowShelf(sampleRate: Float, freqHz: Float, gainDb: Float) {
            if (abs(gainDb) < 0.05f) {
                setUnity(); return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha) / a0).toFloat()
            b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0) / a0).toFloat()
            b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0) / a0).toFloat()
            a2 = (((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            active = true
        }

        fun setPeaking(sampleRate: Float, freqHz: Float, q: Float, gainDb: Float) {
            if (abs(gainDb) < 0.05f) {
                setUnity(); return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha / a
            b0 = ((1.0 + alpha * a) / a0).toFloat()
            b1 = (-2.0 * cosW0 / a0).toFloat()
            b2 = ((1.0 - alpha * a) / a0).toFloat()
            a1 = (-2.0 * cosW0 / a0).toFloat()
            a2 = ((1.0 - alpha / a) / a0).toFloat()
            active = true
        }

        fun setHighShelf(sampleRate: Float, freqHz: Float, gainDb: Float) {
            if (abs(gainDb) < 0.05f) {
                setUnity(); return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha) / a0).toFloat()
            b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0) / a0).toFloat()
            b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0) / a0).toFloat()
            a2 = (((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            active = true
        }

        fun resetState() {
            z1L = 0f; z2L = 0f; z1R = 0f; z2R = 0f
        }

        fun processBlock(left: FloatArray, right: FloatArray, frames: Int) {
            if (!active) return
            val b0 = b0; val b1 = b1; val b2 = b2; val a1 = a1; val a2 = a2
            var s1L = z1L; var s2L = z2L; var s1R = z1R; var s2R = z2R
            for (i in 0 until frames) {
                val xL = left[i]
                val yL = b0 * xL + s1L
                s1L = b1 * xL - a1 * yL + s2L
                s2L = b2 * xL - a2 * yL
                left[i] = yL

                val xR = right[i]
                val yR = b0 * xR + s1R
                s1R = b1 * xR - a1 * yR + s2R
                s2R = b2 * xR - a2 * yR
                right[i] = yR
            }
            z1L = s1L; z2L = s2L; z1R = s1R; z2R = s2R
        }
    }

    @Volatile
    private var pendingConfig: AudioEffectsConfig = AudioEffectsConfig()
    private var appliedConfig: AudioEffectsConfig? = null

    private val bands = Array(5) { StereoBiquad() }
    private val bassBoostFilter = StereoBiquad()
    private var anyEqActive = false
    private var virtualizerSideGain = 1f
    private var leftGain = 1f
    private var rightGain = 1f
    private var forceMono = false

    fun updateConfig(config: AudioEffectsConfig) {
        pendingConfig = config
    }

    private fun applyConfigIfChanged() {
        val cfg = pendingConfig
        if (cfg === appliedConfig) return
        appliedConfig = cfg

        val wasEqActive = anyEqActive
        if (cfg.eqEnabled) {
            val gains = cfg.sanitizedBands
            bands[0].setLowShelf(sampleRate, EqPreset.BAND_FREQUENCIES_HZ[0], gains[0])
            bands[1].setPeaking(sampleRate, EqPreset.BAND_FREQUENCIES_HZ[1], 1.1f, gains[1])
            bands[2].setPeaking(sampleRate, EqPreset.BAND_FREQUENCIES_HZ[2], 1.1f, gains[2])
            bands[3].setPeaking(sampleRate, EqPreset.BAND_FREQUENCIES_HZ[3], 1.1f, gains[3])
            bands[4].setHighShelf(sampleRate, EqPreset.BAND_FREQUENCIES_HZ[4], gains[4])

            val bassDb = cfg.bassBoostPercent.coerceIn(0, 100) * 0.09f // up to +9 dB
            bassBoostFilter.setLowShelf(sampleRate, 85f, bassDb)
            virtualizerSideGain = 1f + cfg.virtualizerPercent.coerceIn(0, 100) * 0.008f // 1.0..1.8
            anyEqActive = bands.any { it.active } || bassBoostFilter.active || virtualizerSideGain > 1.001f
        } else {
            for (b in bands) b.setUnity()
            bassBoostFilter.setUnity()
            virtualizerSideGain = 1f
            anyEqActive = false
        }

        if (!anyEqActive && wasEqActive) {
            for (b in bands) b.resetState()
            bassBoostFilter.resetState()
        }

        val bal = cfg.channelBalance.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
        leftGain = (1f - bal.coerceAtLeast(0f)).coerceIn(0f, 1f)
        rightGain = (1f + bal.coerceAtMost(0f)).coerceIn(0f, 1f)
        forceMono = cfg.forceMono
    }

    fun processBlock(left: FloatArray, right: FloatArray, frames: Int) {
        if (frames <= 0) return
        applyConfigIfChanged()

        if (anyEqActive) {
            for (b in bands) b.processBlock(left, right, frames)
            bassBoostFilter.processBlock(left, right, frames)
            if (virtualizerSideGain > 1.001f && !forceMono) {
                val sideGain = virtualizerSideGain
                for (i in 0 until frames) {
                    val l = left[i]
                    val r = right[i]
                    val mid = (l + r) * 0.5f
                    val side = (l - r) * 0.5f * sideGain
                    left[i] = mid + side
                    right[i] = mid - side
                }
            }
        }

        if (forceMono) {
            for (i in 0 until frames) {
                val m = (left[i] + right[i]) * 0.5f
                left[i] = m
                right[i] = m
            }
        }

        if (leftGain < 0.9999f || rightGain < 0.9999f) {
            val lg = leftGain
            val rg = rightGain
            for (i in 0 until frames) {
                left[i] *= lg
                right[i] *= rg
            }
        }
    }
}

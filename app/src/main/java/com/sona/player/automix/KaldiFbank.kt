package com.sona.player.automix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure-Kotlin Kaldi 80-bin log-mel filterbank matching `kaldi_native_fbank` defaults
 * (`samp_freq=16000, frame_length_ms=25, frame_shift_ms=10, dither=0, snip_edges=true`).
 */
internal object KaldiFbank {
    const val SAMPLE_RATE = 16_000
    const val FRAME_LENGTH = 400
    const val FRAME_SHIFT = 160
    const val NUM_BINS = 80
    private const val FFT_SIZE = 512
    private const val PREEMPH = 0.97
    private const val PCM_SCALE = 32_768.0
    private const val FLT_EPSILON = 1.1920929e-7

    private val poveyWindow = DoubleArray(FRAME_LENGTH) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (FRAME_LENGTH - 1))).pow(0.85)
    }

    // Sparse mel filterbank: for each mel bin, store [firstFftBin, lastFftBinExclusive] and weights.
    private val binStart = IntArray(NUM_BINS)
    private val binWeights = Array(NUM_BINS) { DoubleArray(0) }

    init {
        val melLow = hzToMel(20.0)
        val melHigh = hzToMel(SAMPLE_RATE / 2.0)
        val melDelta = (melHigh - melLow) / (NUM_BINS + 1)
        val fftBinHz = SAMPLE_RATE.toDouble() / FFT_SIZE
        val numFftBins = FFT_SIZE / 2

        for (m in 0 until NUM_BINS) {
            val leftMel = melLow + m * melDelta
            val centerMel = melLow + (m + 1) * melDelta
            val rightMel = melLow + (m + 2) * melDelta
            var first = -1
            var last = -1
            val weights = DoubleArray(numFftBins)
            for (k in 0 until numFftBins) {
                val melK = hzToMel(k * fftBinHz)
                val up = (melK - leftMel) / (centerMel - leftMel)
                val down = (rightMel - melK) / (rightMel - centerMel)
                val w = max(0.0, min(up, down))
                if (w > 0.0) {
                    if (first < 0) first = k
                    last = k
                    weights[k] = w
                }
            }
            if (first >= 0) {
                binStart[m] = first
                binWeights[m] = weights.copyOfRange(first, last + 1)
            }
        }
    }

    private fun hzToMel(hz: Double): Double = 1127.0 * ln(1.0 + hz / 700.0)

    fun frameCount(sampleCount: Int): Int =
        if (sampleCount < FRAME_LENGTH) 0 else 1 + (sampleCount - FRAME_LENGTH) / FRAME_SHIFT

    /** Extracts [frameCount(samples.size) * NUM_BINS] row-major float32 features from [-1..1] mono 16 kHz PCM. */
    fun extract(samples: FloatArray): FloatArray {
        val frames = frameCount(samples.size)
        if (frames == 0) return FloatArray(0)

        val output = FloatArray(frames * NUM_BINS)
        val frame = DoubleArray(FRAME_LENGTH)
        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        val power = DoubleArray(FFT_SIZE / 2)

        for (f in 0 until frames) {
            val offset = f * FRAME_SHIFT
            var sum = 0.0
            for (i in 0 until FRAME_LENGTH) {
                val v = samples[offset + i].toDouble() * PCM_SCALE
                frame[i] = v
                sum += v
            }
            val mean = sum / FRAME_LENGTH
            for (i in 0 until FRAME_LENGTH) {
                frame[i] -= mean
            }
            for (i in FRAME_LENGTH - 1 downTo 1) {
                frame[i] -= PREEMPH * frame[i - 1]
            }
            frame[0] *= (1.0 - PREEMPH)

            for (i in 0 until FRAME_LENGTH) {
                real[i] = frame[i] * poveyWindow[i]
                imag[i] = 0.0
            }
            for (i in FRAME_LENGTH until FFT_SIZE) {
                real[i] = 0.0
                imag[i] = 0.0
            }

            Fft.transform(real, imag)

            for (k in 0 until FFT_SIZE / 2) {
                power[k] = real[k] * real[k] + imag[k] * imag[k]
            }

            val outOffset = f * NUM_BINS
            for (m in 0 until NUM_BINS) {
                val weights = binWeights[m]
                val start = binStart[m]
                var energy = 0.0
                for (j in weights.indices) {
                    energy += weights[j] * power[start + j]
                }
                output[outOffset + m] = ln(max(energy, FLT_EPSILON)).toFloat()
            }
        }
        return output
    }
}

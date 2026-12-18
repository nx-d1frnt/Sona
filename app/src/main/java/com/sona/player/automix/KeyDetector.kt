package com.sona.player.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Estimated tonic (0 = C .. 11 = B) and mode, with a 0..1 heuristic confidence. */
data class MusicalKey(val tonic: Int, val minor: Boolean, val confidence: Float) {
    /** Camelot wheel number 1..12 (e.g. C major = 8B, A minor = 8A). */
    val camelotNumber: Int get() = (tonic * 7 + if (minor) 4 else 7) % 12 + 1
    val camelotLabel: String get() = "$camelotNumber${if (minor) 'A' else 'B'}"

    /** Packed form for storage: 0..11 major, 12..23 minor. */
    val index: Int get() = tonic + if (minor) 12 else 0

    companion object {
        fun fromIndex(index: Int, confidence: Float): MusicalKey? =
            if (index in 0..23) MusicalKey(index % 12, index >= 12, confidence.coerceIn(0f, 1f)) else null

        /** DJ harmonic-mixing compatibility on the Camelot wheel, 0..1. */
        fun compatibility(a: MusicalKey, b: MusicalKey): Float {
            val raw = abs(a.camelotNumber - b.camelotNumber)
            val distance = minOf(raw, 12 - raw)
            val sameMode = a.minor == b.minor
            return when {
                distance == 0 && sameMode -> 1.0f   // Same key
                distance == 0 -> 0.9f               // Relative major/minor
                distance == 1 && sameMode -> 0.9f   // Adjacent (fifth up/down)
                distance == 1 -> 0.6f               // Diagonal
                distance == 2 && sameMode -> 0.55f  // "Energy boost" move
                else -> 0.3f
            }
        }
    }
}

/**
 * Key estimation using Temperley profiles adapted for modern popular music with spectral
 * peak extraction and tuning compensation.
 *
 * Classical Krumhansl-Schmuckler profiles have an inherent mathematical bias towards minor keys
 * and frequently misclassify popular music chord progressions (such as I-iii-vi-IV) as the mediant
 * minor key (e.g. E Major misclassified as G# Minor). Temperley profiles equalize major/minor mean
 * weights and balance natural-minor scale degrees. Peak picking ensures only sinusoidal partials
 * contribute to chroma, eliminating broadband noise and skirt smear.
 */
internal object KeyDetector {
    private const val FFT_SIZE = 8192 // ~1.95 Hz bins at 16 kHz
    private const val HOP = 4096
    private const val MIN_HZ = 65.41 // C2: include bassline root notes
    private const val BASS_CEILING_HZ = 261.63 // C4: emphasize bass/root region
    private const val MAX_HZ = 2_100.0
    private const val PROMINENCE_RADIUS = 8
    private const val PROMINENCE_RATIO = 2.0
    private const val BASS_PROMINENCE_RADIUS = 3
    private const val BASS_PROMINENCE_RATIO = 1.35

    private val MAJOR = doubleArrayOf(5.0, 2.0, 3.5, 2.0, 4.5, 4.0, 2.0, 4.5, 2.0, 3.5, 1.5, 4.0)
    private val MINOR = doubleArrayOf(5.0, 2.0, 3.5, 4.5, 2.0, 4.0, 2.0, 4.5, 3.5, 2.0, 4.0, 1.5)

    private val hann = DoubleArray(FFT_SIZE) { 0.5 - 0.5 * cos(2 * PI * it / (FFT_SIZE - 1)) }

    private class PeakFrame(val midis: DoubleArray, val weights: DoubleArray, val windowWeight: Double)

    /** Multi-window key accumulator that computes one global tuning offset across all windows. */
    class Session {
        private val frames = ArrayList<PeakFrame>()

        fun addWindow(window: AudioWindow, weight: Double = 1.0) {
            extractPeakFrames(window, weight, frames)
        }

        fun estimate(): MusicalKey? {
            if (frames.isEmpty()) return null
            val chroma = DoubleArray(12)
            val used = accumulateWithGlobalTuning(frames, chroma)
            return estimate(chroma, used)
        }
    }

    /** Adds this window's chroma to [chroma] (size 12). Returns the number of frames used. */
    fun accumulate(window: AudioWindow, chroma: DoubleArray): Int {
        require(chroma.size == 12)
        val frames = ArrayList<PeakFrame>()
        extractPeakFrames(window, 1.0, frames)
        if (frames.isEmpty()) return 0
        return accumulateWithGlobalTuning(frames, chroma)
    }

    private fun extractPeakFrames(window: AudioWindow, windowWeight: Double, outFrames: MutableList<PeakFrame>) {
        val samples = window.samples
        if (samples.size < FFT_SIZE) return
        val binHz = window.sampleRate.toDouble() / FFT_SIZE
        val firstBin = (MIN_HZ / binHz).toInt().coerceAtLeast(2)
        val lastBin = (MAX_HZ / binHz).toInt().coerceAtMost(FFT_SIZE / 2 - 2)
        val bassBin = (BASS_CEILING_HZ / binHz).toInt()
        val maxPeaks = lastBin - firstBin + 1
        if (maxPeaks <= 0) return
        val real = DoubleArray(FFT_SIZE)
        val imaginary = DoubleArray(FFT_SIZE)
        val magnitudes = DoubleArray(lastBin + 2)
        val prefixSum = DoubleArray(lastBin + 3)
        val midiScratch = DoubleArray(maxPeaks)
        val weightScratch = DoubleArray(maxPeaks)
        var offset = 0
        while (offset + FFT_SIZE <= samples.size) {
            var energy = 0.0
            for (i in 0 until FFT_SIZE) {
                val s = samples[offset + i].toDouble()
                energy += s * s
                real[i] = s * hann[i]
                imaginary[i] = 0.0
            }
            offset += HOP
            if (energy / FFT_SIZE < 1e-6) continue // Skip silence
            Fft.transform(real, imaginary)
            for (bin in (firstBin - 1)..(lastBin + 1)) {
                magnitudes[bin] = sqrt(real[bin] * real[bin] + imaginary[bin] * imaginary[bin])
            }
            prefixSum[firstBin] = 0.0
            for (bin in firstBin..lastBin) {
                prefixSum[bin + 1] = prefixSum[bin] + magnitudes[bin]
            }
            var count = 0
            for (bin in firstBin..lastBin) {
                val mag = magnitudes[bin]
                if (mag <= 1e-6) continue
                val prev = magnitudes[bin - 1]
                val next = magnitudes[bin + 1]
                // Only retain strict spectral peaks (local maxima) to reject broadband noise and plateaus
                if (mag <= prev || mag <= next) continue
                val radius = if (bin < bassBin) BASS_PROMINENCE_RADIUS else PROMINENCE_RADIUS
                val ratio = if (bin < bassBin) BASS_PROMINENCE_RATIO else PROMINENCE_RATIO
                val lo = maxOf(firstBin, bin - radius)
                val hi = minOf(lastBin, bin + radius)
                val localMean = (prefixSum[hi + 1] - prefixSum[lo]) / (hi - lo + 1)
                if (mag < localMean * ratio) continue
                // Parabolic peak interpolation refines sub-bin frequency and enables tuning estimation
                val denom = prev - 2.0 * mag + next
                val delta = if (abs(denom) > 1e-9) (0.5 * (prev - next) / denom).coerceIn(-0.5, 0.5) else 0.0
                val freq = (bin + delta) * binHz
                midiScratch[count] = 69.0 + 12.0 * ln(freq / 440.0) / ln(2.0)
                weightScratch[count] = if (freq < BASS_CEILING_HZ) mag * 1.35 else mag
                count++
            }
            if (count > 0) {
                outFrames.add(PeakFrame(midiScratch.copyOf(count), weightScratch.copyOf(count), windowWeight))
            }
        }
    }

    private fun accumulateWithGlobalTuning(frames: List<PeakFrame>, chroma: DoubleArray): Int {
        // Estimate global tuning offset in [-0.45 .. +0.45] semitones via circular mean of fractional MIDI pitch
        var sinSum = 0.0
        var cosSum = 0.0
        for (f in frames.indices) {
            val frame = frames[f]
            val midis = frame.midis
            val weights = frame.weights
            val wScale = frame.windowWeight
            for (k in midis.indices) {
                val m = midis[k]
                val frac = m - m.roundToInt() // [-0.5 .. +0.5]
                val angle = 2.0 * PI * frac
                val w = weights[k] * wScale
                sinSum += w * kotlin.math.sin(angle)
                cosSum += w * cos(angle)
            }
        }
        val tuningOffset = if (sinSum * sinSum + cosSum * cosSum > 1e-9) {
            (kotlin.math.atan2(sinSum, cosSum) / (2.0 * PI)).coerceIn(-0.45, 0.45)
        } else 0.0

        val frameChroma = DoubleArray(12)
        var used = 0
        for (f in frames.indices) {
            val frame = frames[f]
            val midis = frame.midis
            val weights = frame.weights
            frameChroma.fill(0.0)
            for (k in midis.indices) {
                val corrected = midis[k] - tuningOffset
                // Soft bilinear interpolation across adjacent pitch classes prevents boundary jitter
                val lower = kotlin.math.floor(corrected)
                val frac = corrected - lower
                val pc0 = ((lower.toInt() % 12) + 12) % 12
                val pc1 = (pc0 + 1) % 12
                frameChroma[pc0] += weights[k] * (1.0 - frac)
                frameChroma[pc1] += weights[k] * frac
            }
            // Per-frame normalisation so loud passages don't dominate the profile.
            val total = frameChroma.sum()
            if (total <= 1e-9) continue
            val w = frame.windowWeight / total
            for (pc in 0 until 12) chroma[pc] += frameChroma[pc] * w
            used++
        }
        return used
    }

    fun estimate(chroma: DoubleArray, frames: Int): MusicalKey? {
        if (frames < 20 || chroma.sum() <= 1e-9) return null
        var best = -2.0
        var secondBest = -2.0
        var bestIndex = -1
        for (index in 0 until 24) {
            val profile = if (index < 12) MAJOR else MINOR
            val tonic = index % 12
            val r = pearson(chroma) { pc -> profile[(pc - tonic + 12) % 12] }
            if (r > best) {
                secondBest = best
                best = r
                bestIndex = index
            } else if (r > secondBest) {
                secondBest = r
            }
        }
        if (bestIndex < 0 || best < 0.3) return null
        val absFit = ((best - 0.3) / 0.5).coerceIn(0.0, 1.0)
        val margin = ((best - secondBest) / 0.12).coerceIn(0.0, 1.0)
        val confidence = (absFit * (0.4 + 0.6 * margin)).toFloat().coerceIn(0f, 1f)
        return MusicalKey.fromIndex(bestIndex, confidence)
    }

    private inline fun pearson(x: DoubleArray, y: (Int) -> Double): Double {
        val meanX = x.average()
        var meanY = 0.0
        for (i in 0 until 12) meanY += y(i)
        meanY /= 12
        var cov = 0.0
        var varX = 0.0
        var varY = 0.0
        for (i in 0 until 12) {
            val dx = x[i] - meanX
            val dy = y(i) - meanY
            cov += dx * dy; varX += dx * dx; varY += dy * dy
        }
        return if (varX * varY > 1e-12) cov / sqrt(varX * varY) else 0.0
    }
}

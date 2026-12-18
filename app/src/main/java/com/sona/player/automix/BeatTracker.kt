package com.sona.player.automix

import kotlin.math.*

/** Local beat grid from multi-band spectral onsets, autocorrelation and measured onset peaks. */
internal object BeatTracker {
    private const val FFT_SIZE = 512
    private const val HOP = 160 // 10 ms at 16 kHz
    private val HANN_WINDOW = DoubleArray(FFT_SIZE) { 0.5 - 0.5 * cos(2 * PI * it / (FFT_SIZE - 1)) }

    fun analyze(window: AudioWindow): BeatSection? {
        if (window.sampleRate != 16_000 || window.samples.size < 16_000 * 5) return null
        val (novelty, bassNovelty) = spectralOnsets(window.samples)
        val mean = novelty.average().toFloat()
        val peak = novelty.maxOrNull() ?: return null
        if (peak < 0.001f) return null
        for (i in novelty.indices) novelty[i] = (novelty[i] - mean * 1.3f).coerceAtLeast(0f)
        val power = novelty.sumOf { it.toDouble() * it }
        if (power <= 1e-8) return null

        // 70..180 BPM; tempo remains uncertain when half/double-time pulses are indistinguishable.
        val minLag = 33
        val maxLag = 86
        val correlation = DoubleArray(maxLag + 1)
        var bestLag = minLag
        var bestWeighted = -1.0
        for (lag in minLag..maxLag) {
            var sum = 0.0
            var powerA = 0.0
            var powerB = 0.0
            for (i in lag until novelty.size) {
                sum += novelty[i].toDouble() * novelty[i - lag]
                powerA += novelty[i].toDouble() * novelty[i]
                powerB += novelty[i - lag].toDouble() * novelty[i - lag]
            }
            val rawCorr = if (powerA * powerB > 1e-12) sum / sqrt(powerA * powerB) else 0.0
            correlation[lag] = rawCorr
            val candidateBpm = 6000.0 / lag
            val prior = exp(-0.5 * (ln(candidateBpm / 120.0) / 0.55).pow(2))
            val weighted = rawCorr * prior
            if (weighted > bestWeighted) {
                bestWeighted = weighted
                bestLag = lag
            }
        }
        val detectedBpm = 6000.0 / bestLag
        if (detectedBpm < 88.0) {
            val center = (bestLag / 2.0).roundToInt()
            val doubleLag = ((center - 1)..(center + 1))
                .filter { it in minLag..maxLag }
                .maxByOrNull { correlation[it] }
            val doubleThreshold = if (detectedBpm < 76.0) 0.35 else 0.58
            if (doubleLag != null && correlation[doubleLag] >= correlation[bestLag] * doubleThreshold) {
                bestLag = doubleLag
            }
        }
        if (correlation[bestLag] < 0.18) return null
        var periodMs = bestLag * 10.0
        if (bestLag > minLag && bestLag < maxLag) {
            val a = correlation[bestLag - 1]
            val b = correlation[bestLag]
            val c = correlation[bestLag + 1]
            val denominator = a - 2 * b + c
            if (abs(denominator) > 1e-9) periodMs += (0.5 * (a - c) / denominator).coerceIn(-0.5, 0.5) * 10
        }

        val peaks = mutableListOf<Double>()
        val strengths = mutableListOf<Float>()
        for (i in 2 until novelty.size - 2) {
            if (novelty[i] < peak * 0.12f || novelty[i] < novelty[i - 1] || novelty[i] <= novelty[i + 1]) continue
            // FFT windows are centered. Compensate their half-window when mapping to source time.
            val time = i * 10.0 + FFT_SIZE * 500.0 / window.sampleRate
            if (peaks.isNotEmpty() && time - peaks.last() < 160) {
                if (novelty[i] > strengths.last()) {
                    peaks[peaks.lastIndex] = time
                    strengths[strengths.lastIndex] = novelty[i]
                }
            } else {
                peaks += time
                strengths += novelty[i]
            }
        }
        if (peaks.size < 6) return null

        // Keep the sub-frame autocorrelation estimate. Adjacent onset intervals are
        // quantized to 10ms and include syncopation; their median can shift the grid
        // by hundreds of milliseconds across a long analysis window.
        val tolerance = min(65.0, periodMs * 0.14)
        var bestBeats = emptyList<Double>()
        var bestQuality = 0.0
        for (origin in peaks.take(24)) {
            val first = origin - floor(origin / periodMs) * periodMs
            val matched = mutableListOf<Double>()
            var expected = first
            var total = 0
            var peakIdx = 0
            while (expected <= novelty.size * 10.0) {
                total++
                while (peakIdx + 1 < peaks.size && abs(peaks[peakIdx + 1] - expected) <= abs(peaks[peakIdx] - expected)) {
                    peakIdx++
                }
                val actual = peaks[peakIdx]
                if (abs(actual - expected) <= tolerance) matched += actual
                expected += periodMs
            }
            val coverage = matched.size.toDouble() / total.coerceAtLeast(1)
            val precision = matched.size.toDouble() / peaks.size
            val quality = coverage * 0.7 + precision * 0.3
            if (quality > bestQuality) {
                bestQuality = quality
                bestBeats = matched
            }
        }
        if (bestBeats.size < 6) return null
        val confidence = (bestQuality * min(1.0, correlation[bestLag] / 0.65)).toFloat().coerceIn(0f, 1f)
        val finalBeats = bestBeats.distinct()
        val phase = detectDownbeatPhase(finalBeats, novelty, bassNovelty, periodMs)
        return BeatSection(
            window.startMs,
            window.endMs,
            (60_000 / periodMs).toFloat(),
            confidence,
            finalBeats.map { window.startMs + it.roundToLong() },
            downbeatPhase = phase
        )
    }

    private fun detectDownbeatPhase(
        beats: List<Double>,
        novelty: FloatArray,
        bassNovelty: FloatArray,
        periodMs: Double
    ): Int {
        if (beats.size < 4) return 0
        var bestPhase = 0
        var maxScore = -1.0
        for (phase in 0..3) {
            var sum = 0.0
            var count = 0
            for (i in beats.indices) {
                if (((beats[i] - beats.first()) / periodMs).roundToInt() % 4 != phase) continue
                val frame = ((beats[i] - FFT_SIZE * 500.0 / 16_000) / 10.0).roundToInt()
                var peak = 0f
                var bassPeak = 0f
                for (f in (frame - 2).coerceAtLeast(0)..(frame + 2).coerceAtMost(novelty.lastIndex)) {
                    if (novelty[f] > peak) peak = novelty[f]
                    if (bassNovelty[f] > bassPeak) bassPeak = bassNovelty[f]
                }
                sum += 0.75 * bassPeak + 0.25 * peak
                count++
            }
            val avg = if (count > 0) sum / count else 0.0
            if (avg > maxScore) {
                maxScore = avg
                bestPhase = phase
            }
        }
        return bestPhase
    }

    private fun spectralOnsets(samples: FloatArray): Pair<FloatArray, FloatArray> {
        val count = (samples.size - FFT_SIZE) / HOP + 1
        val result = FloatArray(count)
        val bassResult = FloatArray(count)
        val real = DoubleArray(FFT_SIZE)
        val imaginary = DoubleArray(FFT_SIZE)
        val previous = DoubleArray(FFT_SIZE / 2)
        for (frame in 0 until count) {
            for (i in 0 until FFT_SIZE) {
                real[i] = samples[frame * HOP + i] * HANN_WINDOW[i]
                imaginary[i] = 0.0
            }
            Fft.transform(real, imaginary)
            var highFlux = 0.0
            var bassFlux = 0.0
            for (bin in 2 until 160) { // ~62..5000 Hz; normalize bass and mid/high bands separately.
                val magnitude = ln(1 + hypot(real[bin], imaginary[bin]))
                val delta = max(0.0, magnitude - previous[bin])
                if (bin <= 6) bassFlux += delta else highFlux += delta
                previous[bin] = magnitude
            }
            if (frame > 0) {
                val bass = bassFlux / 5.0
                val high = highFlux / 153.0
                result[frame] = (0.55 * bass + 0.45 * high).toFloat()
                bassResult[frame] = bass.toFloat()
            }
        }
        return result to bassResult
    }
}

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
        val n = novelty.size
        if (n < 500 || (novelty.maxOrNull() ?: 0f) < 0.001f) return null

        // Local adaptive onset subtraction (~0.8s window) so quiet verses/intros are not zeroed by loud choruses.
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + novelty[i]
        val onset = FloatArray(n)
        var power = 0.0
        for (i in 0 until n) {
            val lo = max(0, i - 40)
            val hi = min(n, i + 41)
            val localMean = (prefix[hi] - prefix[lo]) / (hi - lo)
            val v = (novelty[i] - (localMean * 1.15).toFloat()).coerceAtLeast(0f)
            onset[i] = v
            power += v.toDouble() * v
        }
        if (power <= 1e-8) return null

        // Harmonic comb autocorrelation (lag, 2*lag, 4*lag) across 70..180 BPM.
        val minLag = 33
        val maxLag = 86
        val maxLagExt = min(maxLag * 4, n / 2)
        val corrCache = DoubleArray(maxLagExt + 1) { -1.0 }
        fun autocorr(lag: Int): Double {
            if (corrCache[lag] >= 0.0) return corrCache[lag]
            var sum = 0.0
            var powerA = 0.0
            var powerB = 0.0
            for (i in lag until n) {
                val a = onset[i].toDouble()
                val b = onset[i - lag].toDouble()
                sum += a * b
                powerA += a * a
                powerB += b * b
            }
            val value = if (powerA * powerB > 1e-12) (sum / sqrt(powerA * powerB)).coerceAtLeast(0.0) else 0.0
            corrCache[lag] = value
            return value
        }

        val comb = DoubleArray(maxLag + 1)
        var bestLag = minLag
        var bestWeighted = -1.0
        for (lag in minLag..maxLag) {
            val c1 = autocorr(lag)
            val c2 = if (lag * 2 <= maxLagExt) autocorr(lag * 2) else c1
            val c4 = if (lag * 4 <= maxLagExt) autocorr(lag * 4) else c2
            val score = 0.40 * c1 + 0.32 * c2 + 0.28 * c4
            comb[lag] = score
            val candidateBpm = 6000.0 / lag
            val prior = exp(-0.5 * (ln(candidateBpm / 120.0) / 0.55).pow(2))
            val weighted = score * prior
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
                .maxByOrNull { comb[it] }
            val doubleThreshold = if (detectedBpm < 76.0) 0.42 else 0.65
            if (doubleLag != null && comb[doubleLag] >= comb[bestLag] * doubleThreshold) {
                bestLag = doubleLag
            }
        }

        // Prominence gate rejects flat broadband noise floors and unpitched sustained tones.
        val sortedComb = comb.copyOfRange(minLag, maxLag + 1).sorted()
        val bgMedian = sortedComb[sortedComb.size / 2]
        val prominence = max(0.0, comb[bestLag] - bgMedian)
        if (comb[bestLag] < 0.14 || prominence < 0.04) return null

        var periodFrames = bestLag.toDouble()
        if (bestLag > minLag && bestLag < maxLag) {
            val a = comb[bestLag - 1]
            val b = comb[bestLag]
            val c = comb[bestLag + 1]
            val denominator = a - 2 * b + c
            if (abs(denominator) > 1e-9) periodFrames += (0.5 * (a - c) / denominator).coerceIn(-0.5, 0.5)
        }

        // Ellis dynamic-programming beat tracking keeps phase locked across tempo micro-drift.
        val positives = onset.filter { it > 0f }.sorted()
        val onsetScale = if (positives.isNotEmpty()) {
            positives[((positives.size - 1) * 0.95).toInt()].coerceAtLeast(1e-6f)
        } else 1f
        val obs = FloatArray(n) { min(2.0f, onset[it] / onsetScale) }
        val obsS = FloatArray(n) { i ->
            val prev = if (i > 0) obs[i - 1] else 0f
            val next = if (i + 1 < n) obs[i + 1] else 0f
            0.25f * prev + 0.50f * obs[i] + 0.25f * next
        }

        val minStep = max(20, (periodFrames * 0.5).roundToInt())
        val maxStep = min(n - 1, (periodFrames * 1.5).roundToInt())
        val logPeriod = ln(periodFrames)
        val penalties = FloatArray(maxStep - minStep + 1) { idx ->
            val d = minStep + idx
            (-100.0 * (ln(d.toDouble()) - logPeriod).pow(2)).toFloat()
        }
        val score = FloatArray(n) { obsS[it] }
        val prev = IntArray(n) { -1 }
        for (t in minStep until n) {
            val loP = max(0, t - maxStep)
            val hiP = t - minStep
            var bestPrev = -1
            var bestVal = Float.NEGATIVE_INFINITY
            for (p in loP..hiP) {
                val cand = score[p] + penalties[t - p - minStep]
                if (cand > bestVal) {
                    bestVal = cand
                    bestPrev = p
                }
            }
            if (bestVal > 0f) {
                score[t] = obsS[t] + bestVal
                prev[t] = bestPrev
            }
        }

        val endStart = max(0, n - (periodFrames * 2).roundToInt())
        var cur = endStart
        for (i in endStart + 1 until n) {
            if (score[i] > score[cur]) cur = i
        }
        val framesBt = ArrayList<Int>()
        while (cur >= 0) {
            framesBt.add(cur)
            cur = prev[cur]
        }
        framesBt.reverse()

        // Active span pruning avoids penalizing silent intro/outro tails inside decoded windows.
        val active = framesBt.filter { obsS[it] >= 0.12f }
        if (active.size < 6) return null
        val firstF = active.first()
        val lastF = active.last()
        val spanBeats = framesBt.filter { it in firstF..lastF }
        if (spanBeats.size < 6) return null

        val validDiffs = ArrayList<Int>()
        for (i in 1 until spanBeats.size) {
            val d = spanBeats[i] - spanBeats[i - 1]
            if (d >= periodFrames * 0.85 && d <= periodFrames * 1.15) validDiffs.add(d)
        }
        val refinedPeriod = if (validDiffs.size >= 4) validDiffs.average() else periodFrames
        val periodMs = refinedPeriod * 10.0

        val halfWindowMs = FFT_SIZE * 500.0 / window.sampleRate
        val finalBeats = spanBeats.map { it * 10.0 + halfWindowMs }

        val hitRatio = active.size.toDouble() / spanBeats.size.coerceAtLeast(1)
        val onBeatEnergy = spanBeats.map { obsS[it].toDouble() }.average()
        var spanEnergySum = 0.0
        for (i in firstF..lastF) spanEnergySum += obsS[i].toDouble()
        val spanMeanEnergy = spanEnergySum / (lastF - firstF + 1) + 1e-6
        val contrast = ((onBeatEnergy / spanMeanEnergy - 1.0) / 2.0).coerceIn(0.0, 1.0)
        val periodicity = min(1.0, prominence / 0.22) * min(1.0, comb[bestLag] / 0.32)
        val confidence = ((0.50 * hitRatio + 0.50 * contrast) * sqrt(periodicity)).toFloat().coerceIn(0f, 1f)

        val phase = detectDownbeatPhase(finalBeats, onset, bassNovelty, periodMs)
        return BeatSection(
            window.startMs,
            window.endMs,
            (60_000.0 / periodMs).toFloat(),
            confidence,
            finalBeats.map { window.startMs + it.roundToLong() }.distinct().sorted(),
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

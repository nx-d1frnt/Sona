package com.sona.player.automix

import android.content.Context
import com.sona.player.data.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hybrid background audio analyzer with persistent local disk cache.
 * Decodes targeted windows (Intro, Core/Drop, Outro) via MediaExtractor + MediaCodec
 * to compute BPM, normalized energy, cue-in (silence skip), and mix-out points.
 */
class AudioAnalysisEngine(private val context: Context) {

    private val dbHelper = AnalysisDatabaseHelper(context)
    // Pool of independent interpreters. A single shared instance serialized every parallel track
    // behind one model run (vocal inference dominates analysis time), leaving cores idle.
    private val vocalDetectorSlots = Semaphore(VOCAL_DETECTORS)
    private val idleVocalDetectors = java.util.concurrent.ConcurrentLinkedQueue<VocalDetector>()

    // Waiting for every slot guarantees no interpreter is in use while it is closed.
    suspend fun releaseVocalDetector() {
        repeat(VOCAL_DETECTORS) { vocalDetectorSlots.acquire() }
        try {
            while (true) idleVocalDetectors.poll()?.close() ?: break
        } finally {
            repeat(VOCAL_DETECTORS) { vocalDetectorSlots.release() }
        }
    }

    private suspend fun analyzeVocals(window: AudioWindow): List<VocalSection> = vocalDetectorSlots.withPermit {
        val detector = idleVocalDetectors.poll() ?: VocalDetector(context, VOCAL_THREADS)
        try {
            detector.analyze(window)
        } finally {
            idleVocalDetectors.add(detector)
        }
    }

    private val windowDecoder = AudioWindowDecoder(context)
    private val memoryCache = ConcurrentHashMap<Long, TrackAnalysis>()
    private val cacheFile = File(context.filesDir, "sona_automix_analysis_v7.json")
    private val tempCacheFile = File(context.filesDir, "sona_automix_analysis_v7.json.tmp")
    private val maxParallelDecoders = minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() - 1))
    private val codecSemaphore = Semaphore(maxParallelDecoders)
    private val cacheSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private sealed interface SaveRequest {
        data class Track(val analysis: TrackAnalysis) : SaveRequest
        data class Flush(val done: CompletableDeferred<Unit>) : SaveRequest
    }

    private val saveChannel = Channel<SaveRequest>(Channel.UNLIMITED)

    suspend fun flushPendingWrites() {
        val done = CompletableDeferred<Unit>()
        if (saveChannel.trySend(SaveRequest.Flush(done)).isSuccess) {
            done.await()
        }
    }

    internal companion object {
        private const val VOCAL_DETECTORS = 2
        private val VOCAL_THREADS = maxOf(2, Runtime.getRuntime().availableProcessors() / VOCAL_DETECTORS / 2)

        internal fun selectTrackBpm(beats: List<BeatSection>, coreStartMs: Long): Float? {
            val valid = beats.filter { it.confidence >= 0.30f && it.bpm.isFinite() && it.bpm > 0f }
            if (valid.isEmpty()) return null
            val high = valid.filter { it.confidence >= 0.65f }
            val pool = if (high.isNotEmpty()) high else valid
            fun foldTo(bpm: Float, anchor: Float): Float {
                val halfDiff = abs(bpm * 0.5f - anchor)
                val dblDiff = abs(bpm * 2f - anchor)
                val directDiff = abs(bpm - anchor)
                return when {
                    dblDiff < directDiff && bpm * 2f <= 180f -> bpm * 2f
                    halfDiff < directDiff && bpm * 0.5f >= 70f -> bpm * 0.5f
                    else -> bpm
                }
            }
            var bestWeight = -1f
            var bestBpm = pool.first().bpm
            for (anchorSection in pool) {
                val anchor = anchorSection.bpm
                var weightSum = 0f
                var weightedBpmSum = 0f
                for (section in pool) {
                    val folded = foldTo(section.bpm, anchor)
                    if (abs(folded - anchor) / anchor <= 0.04f) {
                        val w = section.confidence * if (section.startMs == coreStartMs) 1.15f else 1f
                        weightSum += w
                        weightedBpmSum += folded * w
                    }
                }
                if (weightSum > bestWeight) {
                    bestWeight = weightSum
                    bestBpm = weightedBpmSum / weightSum
                }
            }
            return bestBpm
        }
        private val threadCounter = AtomicInteger(1)
        internal val backgroundDispatcher: CoroutineDispatcher = Executors.newCachedThreadPool { runnable ->
            Thread({
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                } catch (_: Throwable) {
                    // Unit tests run on JVM without Android Process stub.
                }
                runnable.run()
            }, "sona-analysis-${threadCounter.getAndIncrement()}").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }.asCoroutineDispatcher()
    }

    init {
        cacheSaveScope.launch {
            for (req in saveChannel) {
                when (req) {
                    is SaveRequest.Track -> try {
                        dbHelper.insertOrUpdate(req.analysis)
                    } catch (_: Exception) {}
                    is SaveRequest.Flush -> req.done.complete(Unit)
                }
            }
        }
        loadCacheFromDisk()
    }

    fun getCached(songId: Long): TrackAnalysis? = memoryCache[songId]

    fun getAllCached(): Map<Long, TrackAnalysis> = Collections.unmodifiableMap(memoryCache)

    fun needsAnalysis(songId: Long): Boolean {
        val cached = memoryCache[songId] ?: return true
        if (cached.analysisFailed) return false
        return !cached.isComplete || !cached.hasCurrentVocalAnalysis
    }

    suspend fun analyzeSong(song: Song, force: Boolean = false): TrackAnalysis {
        memoryCache[song.id]?.takeIf { !force && (it.analysisFailed || (it.isComplete && it.hasCurrentVocalAnalysis)) }?.let { return it }

        val analysis = codecSemaphore.withPermit {
            memoryCache[song.id]?.takeIf { !force && (it.analysisFailed || (it.isComplete && it.hasCurrentVocalAnalysis)) }?.let { return@withPermit it }
            val existing = if (force) null else memoryCache[song.id]?.takeIf { it.featureAnalysisAttempted }
            val computed = withContext(backgroundDispatcher) {
                // Shared model inference is serialized. Allow for the other in-flight
                // tracks too; on slower devices a single vocal pass can take ~45s.
                withTimeoutOrNull(90_000L * maxParallelDecoders) {
                    if (existing == null) decodeAndAnalyze(song) else enrichMissing(song, existing)
                }
            }
            val result = computed ?: existing ?: createFallbackAnalysis(song)
            if (computed != null || existing == null) {
                memoryCache[song.id] = result
                saveTrackToDisk(result)
            }
            result
        }

        return analysis
    }

    // Extend older entries in place: cached beats survive and stale/missing vocals are refreshed.
    // Only missing or outdated passes are computed from the streamed decoded windows.
    private suspend fun enrichMissing(song: Song, existing: TrackAnalysis): TrackAnalysis {
        val duration = existing.durationMs
        val ranges = analysisWindowRanges(duration)
        val energyScores = mutableListOf<Float>()
        val loudnessSections = mutableListOf<LoudnessSection>()
        val timbreWindows = mutableListOf<Pair<BeatTracker.WindowTimbre, Double>>()
        val keySession = KeyDetector.Session()
        val vocals = mutableListOf<VocalSection>()
        var windowIdx = 0

        AnalysisPipeline.processStream(
            produce = { emit ->
                windowDecoder.decodeWindows(song, ranges) { emit(it) }
            },
            consume = { window ->
                val idx = windowIdx++
                if (!existing.hasCurrentEnergyAnalysis) {
                    TrackEnergyAnalyzer.windowScore(window)?.let { energyScores += it }
                }
                if (!existing.loudnessAnalyzed) {
                    LoudnessAnalyzer.analyze(window)?.let { loudnessSections += it }
                }
                if (!existing.timbreAnalyzed) {
                    BeatTracker.analyzeTimbre(window)?.let { timbreWindows += it to if (idx == 1) 2.0 else 1.0 }
                }
                if (!existing.keyAnalyzed) {
                    keySession.addWindow(window, weight = if (idx == 1) 2.0 else 1.0)
                }
                if (!existing.hasCurrentVocalAnalysis) {
                    try {
                        vocals += analyzeVocals(window)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        android.util.Log.w("SonaAnalysis", "Failed to enrich vocals", failure)
                    }
                }
            },
            dispatcher = backgroundDispatcher
        )

        var result = existing
        if (!existing.hasCurrentEnergyAnalysis) {
            TrackEnergyAnalyzer.combineWindowScores(energyScores, existing.bpm)?.let { energy ->
                result = result.copy(energy = energy, energyAnalysisVersion = TrackEnergyAnalyzer.VERSION)
            }
        }
        if (!existing.loudnessAnalyzed) {
            result = result.copy(loudnessSections = loudnessSections, loudnessAnalyzed = true)
        }
        if (!existing.timbreAnalyzed) {
            val (centroid, flatness) = combineTimbre(timbreWindows)
            result = result.copy(spectralCentroid = centroid, spectralFlatness = flatness, timbreAnalyzed = true)
        }
        if (!existing.keyAnalyzed) {
            val key = keySession.estimate()
            result = result.copy(keyIndex = key?.index ?: -1, keyConfidence = key?.confidence ?: 0f, keyAnalyzed = true)
        }
        if (!result.hasCurrentVocalAnalysis && vocals.isNotEmpty()) {
            result = result.copy(vocalSections = vocals, vocalAnalysisVersion = VocalActivity.VERSION)
        }
        return result
    }

    // Fresh analysis and enrichment must sample identical sections of the track.
    private fun analysisWindowRanges(durationMs: Long): List<Pair<Long, Long>> {
        val introMs = min(24_000L, durationMs * 35L / 100L)
        val coreStartMs = (durationMs * 0.48f).toLong()
        val coreMs = (durationMs * 0.22f).toLong().coerceIn(14_000L, 42_000L)
        val outroMs = (durationMs * 0.28f).toLong().coerceIn(18_000L, 38_000L)
            .coerceAtMost(durationMs / 2)
        return listOf(0L to introMs, coreStartMs to coreMs, (durationMs - outroMs) to outroMs)
    }

    private suspend fun decodeAndAnalyze(song: Song): TrackAnalysis {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val durationMs = song.durationMs.coerceAtLeast(15_000L)

        val windowRanges = analysisWindowRanges(durationMs)
        val beats = mutableListOf<BeatSection>()
        val vocals = mutableListOf<VocalSection>()
        val loudnessSections = mutableListOf<LoudnessSection>()
        val energyScores = mutableListOf<Float>()
        val timbreWindows = mutableListOf<Pair<BeatTracker.WindowTimbre, Double>>()
        val keySession = KeyDetector.Session()
        var decodeMs = 0L
        var beatMs = 0L
        var vocalMs = 0L
        var keyMs = 0L
        var classifierAvailable = true
        var windowCount = 0

        var introFrames = FloatArray(0)
        var introBass = FloatArray(0)
        var coreFrames = FloatArray(0)
        var coreBass = FloatArray(0)
        var coreStartMs = windowRanges[1].first
        var outroFrames = FloatArray(0)
        var outroBass = FloatArray(0)
        var outroStartMs = windowRanges[2].first

        AnalysisPipeline.processStream(
            produce = { emit ->
                var before = android.os.SystemClock.elapsedRealtime()
                windowDecoder.decodeWindows(song, windowRanges) { window ->
                    decodeMs += android.os.SystemClock.elapsedRealtime() - before
                    emit(window)
                    // Waiting for the inference worker is not decoding time.
                    before = android.os.SystemClock.elapsedRealtime()
                }
            },
            consume = { window ->
                val idx = windowCount++
                when (idx) {
                    0 -> {
                        introFrames = window.rmsEnvelope(25)
                        introBass = window.bassEnvelope(25)
                    }
                    1 -> {
                        coreStartMs = window.startMs
                        coreFrames = window.rmsEnvelope(25)
                        coreBass = window.bassEnvelope(25)
                    }
                    2 -> {
                        outroStartMs = window.startMs
                        outroFrames = window.rmsEnvelope(40)
                        outroBass = window.bassEnvelope(40)
                    }
                }
                TrackEnergyAnalyzer.windowScore(window)?.let { energyScores += it }

                val beforeBeats = android.os.SystemClock.elapsedRealtime()
                val rhythmAndTimbre = BeatTracker.analyzeWithTimbre(window)
                rhythmAndTimbre.beats?.let { beats += it }
                rhythmAndTimbre.timbre?.let { timbreWindows += it to if (idx == 1) 2.0 else 1.0 }
                beatMs += android.os.SystemClock.elapsedRealtime() - beforeBeats

                val beforeKey = android.os.SystemClock.elapsedRealtime()
                keySession.addWindow(window, weight = if (idx == 1) 2.0 else 1.0)
                keyMs += android.os.SystemClock.elapsedRealtime() - beforeKey

                LoudnessAnalyzer.analyze(window)?.let { loudnessSections += it }

                val beforeVocals = android.os.SystemClock.elapsedRealtime()
                if (classifierAvailable) {
                    try {
                        vocals += analyzeVocals(window)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        classifierAvailable = false
                        android.util.Log.w("SonaAnalysis", "Vocal classifier unavailable", failure)
                    } catch (failure: LinkageError) {
                        classifierAvailable = false
                        android.util.Log.w("SonaAnalysis", "Vocal runtime unavailable", failure)
                    }
                }
                vocalMs += android.os.SystemClock.elapsedRealtime() - beforeVocals
            },
            dispatcher = backgroundDispatcher
        )
        android.util.Log.i("SonaAnalysisPerf", "song=${song.id} decodeMs=$decodeMs beatMs=$beatMs keyMs=$keyMs vocalMs=$vocalMs wallMs=${android.os.SystemClock.elapsedRealtime()-startedAt}")
        if (windowCount == 0) {
            return createFallbackAnalysis(song)
        }
        val effectiveCoreFrames = when {
            coreFrames.isNotEmpty() -> coreFrames
            introFrames.isNotEmpty() -> introFrames
            else -> outroFrames
        }
        if (effectiveCoreFrames.isEmpty()) {
            return createFallbackAnalysis(song)
        }

        val avgRms = effectiveCoreFrames.average().toFloat()
        val peakRms = (effectiveCoreFrames.maxOrNull() ?: 0.2f).coerceAtLeast(0.01f)

        // 2. Compute BPM via onset flux autocorrelation on 40 Hz core envelope (with half-time octave folding)
        val coreLevelPrior = ((20f * log10(avgRms.coerceAtLeast(0.0005f)) + 38f) / 32f)
            .coerceIn(0.12f, 0.98f)
        val measuredBpm = selectTrackBpm(beats, coreStartMs)
        val estimatedBpm = measuredBpm ?: estimateBpmFromEnvelope(
            envelope = effectiveCoreFrames,
            envelopeHz = 40f,
            coreLevelPrior = coreLevelPrior,
            songId = song.id
        )

        // 3. Estimate acoustic intensity across all decoded structural windows.
        val normalizedEnergy = TrackEnergyAnalyzer.combineWindowScores(energyScores, estimatedBpm)
            ?: return createFallbackAnalysis(song)

        // 4. Recommended DJ Transition Duration based on BPM (8 bars / 16 beats of musical overlap)
        val recommendedMixDurationMs = when {
            estimatedBpm >= 132f -> 9500L
            estimatedBpm >= 112f -> 11000L
            else -> 12500L
        }

        // 5. Compute Smart Phrase & Beat-Drop Entry Points (cueInMs & deepCueInMs)
        val (cueInMs, deepCueInMs) = if (introFrames.isNotEmpty()) {
            findSmartEntryPoints(
                introFrames = introFrames,
                introBass = introBass,
                frameDurationMs = 25L,
                avgCoreRms = avgRms,
                peakCoreRms = peakRms,
                estimatedBpm = estimatedBpm,
                recommendedMixDurationMs = recommendedMixDurationMs,
                durationMs = durationMs
            )
        } else 0L to 0L

        // 6. Compute Structural Outro Phrase Mix-Out point (70%..90% of track, adapting per song)
        val mixOutMs = if (outroFrames.isNotEmpty()) {
            findOutroTransitionPoint(
                outroFrames = outroFrames,
                outroBass = outroBass,
                outroStartMs = outroStartMs,
                frameDurationMs = 40L,
                avgCoreRms = avgRms,
                estimatedBpm = estimatedBpm,
                recommendedMixDurationMs = recommendedMixDurationMs,
                durationMs = durationMs
            )
        } else {
            (durationMs * 0.82f).toLong().coerceIn(
                (durationMs * 0.72f).toLong(),
                (durationMs - recommendedMixDurationMs - 1500L).coerceAtLeast((durationMs * 0.72f).toLong())
            )
        }

        // 7. Compute Mid-Track Breakdown / Post-Chorus Mix-Out point (strictly >= 50% of track: 50%..67%)
        val midPoint = MidTrackTransitionDetector.detect(
            coreFrames = effectiveCoreFrames,
            coreStartMs = coreStartMs,
            frameDurationMs = 25L,
            estimatedBpm = estimatedBpm,
            durationMs = durationMs,
            mixOutMs = mixOutMs,
            bassFrames = if (coreBass.isNotEmpty()) coreBass else introBass
        )

        val key = keySession.estimate()
        val (spectralCentroid, spectralFlatness) = combineTimbre(timbreWindows)

        return TrackAnalysis(
            songId = song.id,
            bpm = estimatedBpm,
            energy = normalizedEnergy,
            cueInMs = cueInMs,
            mixOutMs = mixOutMs,
            midMixOutMs = midPoint.positionMs,
            midMixConfidence = midPoint.confidence,
            beatSections = beats,
            vocalSections = vocals,
            loudnessSections = loudnessSections,
            loudnessAnalyzed = true,
            keyIndex = key?.index ?: -1,
            keyConfidence = key?.confidence ?: 0f,
            keyAnalyzed = true,
            spectralCentroid = spectralCentroid,
            spectralFlatness = spectralFlatness,
            timbreAnalyzed = true,
            deepCueInMs = deepCueInMs,
            crossfadeDurationMs = recommendedMixDurationMs,
            durationMs = durationMs
        )
    }

    /**
     * Analyzes the first 26s of the track (in 500ms musical blocks combining RMS energy + percussive onset flux)
     * to find:
     * 1. [cueInMs]: Skips beatless intros, skits, ambient pads, and slow build-ups so the incoming track's
     *    first real beat/drop lands right on the DJ Bass Swap (50% of transition).
     * 2. [deepCueInMs]: Finds a deeper high-energy hook/drop entry point (up to 26s into the track) for
     *    Mid-Track DJ mode and high-energy transitions.
     */
    private fun findSmartEntryPoints(
        introFrames: FloatArray,
        introBass: FloatArray,
        frameDurationMs: Long,
        avgCoreRms: Float,
        peakCoreRms: Float,
        estimatedBpm: Float,
        recommendedMixDurationMs: Long,
        durationMs: Long
    ): Pair<Long, Long> {
        if (introFrames.size < 40) return 0L to min(4000L, durationMs / 6)

        // First audible sound frame (skip pure digital silence)
        val silenceThreshold = max(0.014f, peakCoreRms * 0.10f)
        val firstAudibleIdx = introFrames.indexOfFirst { it >= silenceThreshold }.coerceAtLeast(0)
        val firstAudibleMs = (firstAudibleIdx * frameDurationMs - 100L).coerceAtLeast(0L)

        // Group 25ms frames into 500ms phrase blocks (20 frames per block)
        val framesPerBlock = (500L / frameDurationMs).toInt().coerceAtLeast(4)
        val numBlocks = introFrames.size / framesPerBlock
        if (numBlocks < 6) return firstAudibleMs to firstAudibleMs

        val blockRms = FloatArray(numBlocks)
        val blockOnset = FloatArray(numBlocks)
        val blockGroove = FloatArray(numBlocks)

        val useBass = introBass.size == introFrames.size
        for (b in 0 until numBlocks) {
            var rmsSum = 0f
            var bassSum = 0f
            var fluxSum = 0f
            val startIdx = b * framesPerBlock
            for (k in 0 until framesPerBlock) {
                val cur = introFrames[startIdx + k]
                val prev = if (startIdx + k > 0) introFrames[startIdx + k - 1] else cur
                rmsSum += cur
                if (useBass) bassSum += introBass[startIdx + k]
                if (cur > prev) {
                    fluxSum += (cur - prev)
                }
            }
            blockRms[b] = rmsSum / framesPerBlock
            blockOnset[b] = fluxSum / framesPerBlock
            val blockBass = if (useBass) bassSum / framesPerBlock else 0f
            // Combined groove intensity: weights percussive transient punch and bass presence so beatless pads score low
            blockGroove[b] = blockRms[b] * 0.55f + blockOnset[b] * 2.2f + blockBass * 0.50f
        }

        val maxIntroGroove = (blockGroove.maxOrNull() ?: avgCoreRms).coerceAtLeast(0.02f)

        // Detect the biggest upward "Beat Drop / Groove Entry" step-jump across adjacent 2-second windows (4 blocks)
        var bestJumpBlock = -1
        var bestJumpRatio = 1.0f
        val fullGrooveThreshold = max(avgCoreRms * 0.58f, maxIntroGroove * 0.62f)

        for (b in 3 until numBlocks - 2) {
            val beforeAvg = (blockGroove[b - 3] + blockGroove[b - 2] + blockGroove[b - 1]) / 3f
            val afterAvg = (blockGroove[b] + blockGroove[b + 1] + blockGroove[b + 2]) / 3f
            // If the section after block b is strong and significantly punchier than the intro before it:
            if (afterAvg >= fullGrooveThreshold * 0.80f && afterAvg > beforeAvg * 1.38f) {
                val jumpScore = (afterAvg - beforeAvg) / beforeAvg.coerceAtLeast(0.015f)
                if (jumpScore > bestJumpRatio) {
                    bestJumpRatio = jumpScore
                    bestJumpBlock = b
                }
            }
        }

        // Also find the first block that reaches full sustained groove energy
        val firstFullGrooveBlock = blockGroove.indexOfFirst { it >= fullGrooveThreshold }

        // Determine where the main beat/groove actually kicks in
        val beatDropBlock = when {
            bestJumpBlock >= 4 -> bestJumpBlock
            firstFullGrooveBlock >= 4 -> firstFullGrooveBlock
            else -> firstFullGrooveBlock.coerceAtLeast(0)
        }
        val beatDropMs = beatDropBlock * 500L

        // One 4-beat bar duration in ms (e.g. 2000ms at 120 BPM)
        val barMs = ((60_000f / estimatedBpm.coerceIn(75f, 170f)) * 4f).toLong().coerceIn(1400L, 3200L)
        // Pre-roll so that if the beat drops late in the intro, the Bass Swap (at ~48% of mix) lands on the Beat Drop!
        val bassSwapLeadMs = (recommendedMixDurationMs * 0.44f).toLong().coerceIn(barMs, barMs * 2)

        val maxAllowedCueMs = (durationMs * 0.28f).toLong().coerceAtMost(24_000L)

        val smartCueInMs = when {
            // Case A: Track has a long intro/skit/ambient build-up before the beat drops (>= 5.0s)
            beatDropMs >= 5000L -> {
                // If the pre-drop section is audible (a riser/vocal intro), start `bassSwapLeadMs` before the drop
                // so the pre-drop plays during the High-Pass entry and the Beat Drop hits right on the Bass Swap!
                // If the pre-drop was practically silent/quiet, jump closer (1 bar before the drop).
                val preDropRms = blockRms[(beatDropBlock - 2).coerceAtLeast(0)]
                val leadIn = if (preDropRms >= avgCoreRms * 0.25f) bassSwapLeadMs else (barMs / 2)
                (beatDropMs - leadIn).coerceIn(firstAudibleMs, maxAllowedCueMs)
            }
            // Case B: Track starts with a moderate 2..5s intro before the beat
            beatDropMs >= 2000L -> {
                (beatDropMs - (barMs / 2)).coerceIn(firstAudibleMs, maxAllowedCueMs)
            }
            // Case C: Track drops the beat right away, but check if there's a stronger 8-bar phrase drop later
            else -> firstAudibleMs
        }

        // Compute deepCueInMs: look in the 8s .. 25s region for the strongest hook/drop phrase
        var deepestPeakBlock = beatDropBlock
        var deepestPeakScore = -1f
        val deepStartBlock = (8000L / 500L).toInt().coerceAtMost(numBlocks - 1)
        for (b in deepStartBlock until numBlocks) {
            if (blockGroove[b] > deepestPeakScore) {
                deepestPeakScore = blockGroove[b]
                deepestPeakBlock = b
            }
        }
        val deepTargetMs = (deepestPeakBlock * 500L - barMs).coerceIn(smartCueInMs, maxAllowedCueMs)

        return smartCueInMs to deepTargetMs
    }

    /**
     * Analyzes the last 28% of the track (18..38s) in 400ms phrase blocks to find the exact structural
     * outro boundary (where the final chorus drops into the outro beat/fade or before trailing silence),
     * so Classic Outro Mix adapts dynamically to each track (70%..90% of duration).
     */
    private fun findOutroTransitionPoint(
        outroFrames: FloatArray,
        outroBass: FloatArray,
        outroStartMs: Long,
        frameDurationMs: Long,
        avgCoreRms: Float,
        estimatedBpm: Float,
        recommendedMixDurationMs: Long,
        durationMs: Long
    ): Long {
        val minMixOut = (durationMs * 0.70f).toLong()
        val maxMixOut = (durationMs - recommendedMixDurationMs - 2000L).coerceAtLeast(minMixOut)
        if (outroFrames.size < 25 || maxMixOut <= minMixOut) {
            return maxMixOut
        }

        val framesPerBlock = (400L / frameDurationMs).toInt().coerceAtLeast(4)
        val numBlocks = outroFrames.size / framesPerBlock
        if (numBlocks < 8) return maxMixOut

        val useBass = outroBass.size == outroFrames.size
        val blockRms = FloatArray(numBlocks)
        val blockGroove = FloatArray(numBlocks)
        for (b in 0 until numBlocks) {
            var rmsSum = 0f
            var bassSum = 0f
            var fluxSum = 0f
            val offset = b * framesPerBlock
            for (k in 0 until framesPerBlock) {
                val cur = outroFrames[offset + k]
                val prev = if (offset + k > 0) outroFrames[offset + k - 1] else cur
                rmsSum += cur
                if (useBass) bassSum += outroBass[offset + k]
                if (cur > prev) fluxSum += (cur - prev)
            }
            blockRms[b] = rmsSum / framesPerBlock
            val blockBass = if (useBass) bassSum / framesPerBlock else 0f
            blockGroove[b] = blockRms[b] * 0.65f + (fluxSum / framesPerBlock) * 1.8f + blockBass * 0.55f
        }

        // 1. Find where audible groove ends (before final fade-out / trailing silence)
        val silenceFloor = max(0.022f, avgCoreRms * 0.45f)
        var lastAudibleBlock = numBlocks - 1
        while (lastAudibleBlock > 4 && blockRms[lastAudibleBlock] < silenceFloor) {
            lastAudibleBlock--
        }
        val audibleEndMs = outroStartMs + (lastAudibleBlock * 400L)

        // 2. Search for the strongest Final-Chorus -> Outro phrase step-down (across 3.2s windows = 8 blocks)
        var bestStepDownBlock = -1
        var bestStepDownScore = 0f
        val windowBlocks = 7 // 2.8s before vs 2.8s after

        for (b in windowBlocks until (lastAudibleBlock - 3).coerceAtLeast(windowBlocks)) {
            val blockTimeMs = outroStartMs + (b * 400L)
            if (blockTimeMs < minMixOut || blockTimeMs > maxMixOut + 4000L) continue

            var beforeSum = 0f
            var afterSum = 0f
            for (k in 1..windowBlocks) {
                beforeSum += blockGroove[b - k]
                if (b + k - 1 < numBlocks) afterSum += blockGroove[b + k - 1]
            }
            val beforeAvg = beforeSum / windowBlocks
            val afterAvg = afterSum / windowBlocks

            if (beforeAvg >= avgCoreRms * 0.55f && afterAvg < beforeAvg * 0.86f) {
                val dropScore = (beforeAvg - afterAvg) / beforeAvg.coerceAtLeast(0.02f)
                if (dropScore > bestStepDownScore) {
                    bestStepDownScore = dropScore
                    bestStepDownBlock = b
                }
            }
        }

        val barMs = ((60_000f / estimatedBpm.coerceIn(75f, 170f)) * 4f).toLong().coerceIn(1400L, 3000L)
        val candidateMs = if (bestStepDownBlock >= 0 && bestStepDownScore >= 0.14f) {
            // Start the mix ~1 bar before the outro step-down so the Bass Swap lands right in the outro groove
            val stepDownMs = outroStartMs + (bestStepDownBlock * 400L)
            min(stepDownMs - barMs, audibleEndMs - recommendedMixDurationMs)
        } else {
            audibleEndMs - recommendedMixDurationMs - 1500L
        }

        return candidateMs.coerceIn(minMixOut, maxMixOut)
    }

    /**
     * Estimates BPM in range [76 .. 172] using onset-strength envelope autocorrelation
     * with automatic half-time -> double-time octave folding for energetic pop/electronic tracks.
     */
    private fun estimateBpmFromEnvelope(
        envelope: FloatArray,
        envelopeHz: Float,
        coreLevelPrior: Float,
        songId: Long
    ): Float {
        if (envelope.size < 60) return fallbackBpmForId(songId)

        // 1. First-order positive onset flux (accentuates drum transients / beats)
        val onset = FloatArray(envelope.size)
        for (i in 1 until envelope.size) {
            val diff = envelope[i] - envelope[i - 1]
            onset[i] = if (diff > 0f) diff else 0f
        }

        // Normalize onset
        val mean = onset.average().toFloat()
        for (i in onset.indices) {
            onset[i] = (onset[i] - mean).coerceAtLeast(0f)
        }

        // 2. Autocorrelation for lags corresponding to 72 BPM .. 172 BPM
        // lag = (60 / BPM) * envelopeHz
        val minLag = ((60f / 172f) * envelopeHz).roundToInt().coerceAtLeast(1)
        val maxLag = ((60f / 72f) * envelopeHz).roundToInt().coerceAtMost(onset.size / 2)
        if (maxLag <= minLag) return fallbackBpmForId(songId)

        val corrByLag = FloatArray(maxLag + 1)
        var bestLag = -1
        var bestCorr = -1f

        for (lag in minLag..maxLag) {
            var sum = 0f
            val count = onset.size - lag
            for (i in 0 until count) {
                sum += onset[i] * onset[i + lag]
            }
            // Perceptual tempo prior: slight preference toward club/pop/electronic range (92..152 BPM)
            val candidateBpm = (60f * envelopeHz) / lag
            val priorWeight = if (candidateBpm in 92f..152f) 1.14f else 1.0f
            val corr = (sum / count) * priorWeight
            corrByLag[lag] = corr

            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }

        if (bestLag <= 0 || bestCorr <= 0.00001f) {
            return fallbackBpmForId(songId)
        }

        var refinedLag = bestLag.toFloat()
        if (bestLag > minLag && bestLag < maxLag) {
            val a = corrByLag[bestLag - 1]
            val b = corrByLag[bestLag]
            val c = corrByLag[bestLag + 1]
            val denom = a - 2f * b + c
            if (abs(denom) > 1e-9f) {
                refinedLag += (0.5f * (a - c) / denom).coerceIn(-0.5f, 0.5f)
            }
        }
        var rawBpm = (60f * envelopeHz) / refinedLag
        // Octave folding: if autocorrelation locked onto a 2-bar half-time subharmonic (e.g. 73 BPM instead of 146 BPM),
        // double only when double-time correlation strongly supports it.
        if (rawBpm < 88f) {
            val halfLag = (bestLag / 2).coerceIn(minLag, maxLag)
            val doubleTimeCorr = corrByLag[halfLag]
            if (doubleTimeCorr >= bestCorr * 0.58f) {
                rawBpm *= 2f
            }
        }

        return ((rawBpm * 10f).roundToInt() / 10f).coerceIn(76f, 172f)
    }

    private fun createFallbackAnalysis(song: Song): TrackAnalysis {
        val duration = song.durationMs.coerceAtLeast(15_000L)
        val bpm = fallbackBpmForId(song.id)
        val hashOffset = (abs(song.id.hashCode()) % 15) // 0..14% deterministic per-song spread if fallback is ever used
        val energy = 0.5f // Neutral placeholder; a song ID contains no acoustic evidence.
        val mixDuration = 10500L
        val mixOut = (duration - mixDuration - 3500L - (hashOffset * 400L))
            .coerceIn((duration * 0.72f).toLong(), (duration * 0.89f).toLong())
        val midFraction = 0.52f + (hashOffset / 100f) // 52% .. 66%
        val midMixOut = (duration * midFraction).toLong().coerceAtMost(mixOut - 6000L)
        return TrackAnalysis(
            songId = song.id,
            bpm = bpm,
            energy = energy,
            energyAnalysisVersion = 0,
            cueInMs = 800L,
            mixOutMs = mixOut,
            midMixOutMs = midMixOut,
            crossfadeDurationMs = mixDuration,
            loudnessAnalyzed = true,
            keyAnalyzed = true, // Decode failed; don't retry the key pass forever
            timbreAnalyzed = true,
            durationMs = duration,
            analysisFailed = true
        )
    }

    private fun combineTimbre(weighted: List<Pair<BeatTracker.WindowTimbre, Double>>): Pair<Float, Float> {
        if (weighted.isEmpty()) return -1f to -1f
        var wSum = 0.0
        var cSum = 0.0
        var fSum = 0.0
        for ((timbre, w) in weighted) {
            cSum += timbre.centroid * w
            fSum += timbre.flatness * w
            wSum += w
        }
        return if (wSum > 0.0) (cSum / wSum).toFloat() to (fSum / wSum).toFloat() else -1f to -1f
    }

    private fun fallbackBpmForId(songId: Long): Float {
        val commonBpms = floatArrayOf(96f, 102f, 110f, 118f, 120f, 124f, 128f, 132f, 140f)
        return commonBpms[(abs(songId) % commonBpms.size).toInt()]
    }

    private fun loadCacheFromDisk() {
        try {
            val fromDb = dbHelper.getAll()
            if (fromDb.isNotEmpty()) {
                memoryCache.putAll(fromDb)
                return
            }
            // Migrate legacy cache from JSON if SQLite is empty
            val sourceFile = when {
                cacheFile.exists() && cacheFile.length() > 2L -> cacheFile
                tempCacheFile.exists() && tempCacheFile.length() > 2L -> tempCacheFile
                else -> return
            }
            val jsonStr = sourceFile.readText()
            val array = JSONArray(jsonStr)
            val migrated = mutableListOf<TrackAnalysis>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val dur = obj.getLong("durationMs").coerceAtLeast(15_000L)
                val rawMid = obj.optLong("midMixOutMs", (dur * 0.56f).toLong())
                val safeMid = rawMid.coerceIn((dur * 0.50f).toLong(), (dur * 0.67f).toLong())
                val item = TrackAnalysis(
                    songId = obj.getLong("songId"),
                    bpm = obj.getDouble("bpm").toFloat(),
                    energy = obj.getDouble("energy").toFloat(),
                    energyAnalysisVersion = 0, // Legacy energy was core loudness only.
                    cueInMs = obj.getLong("cueInMs"),
                    mixOutMs = obj.getLong("mixOutMs"),
                    midMixOutMs = safeMid,
                    midMixConfidence = obj.optDouble("midMixConfidence", 0.0).toFloat()
                        .takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f,
                    deepCueInMs = obj.optLong("deepCueInMs", obj.getLong("cueInMs")),
                    crossfadeDurationMs = obj.getLong("crossfadeDurationMs"),
                    durationMs = dur,
                    beatSections = readBeatSections(obj.optJSONArray("beats")),
                    vocalSections = readVocalSections(obj.optJSONArray("vocals")),
                    vocalAnalysisVersion = 0, // Legacy scores came from YAMNet alone.
                    loudnessSections = readLoudnessSections(obj.optJSONArray("loudness")),
                    featureAnalysisAttempted = (obj.optInt("featuresVersion", 0) >= 1 ||
                        (obj.optJSONArray("vocals")?.length() ?: 0) > 0 ||
                            (obj.optJSONArray("beats")?.length() ?: 0) > 0 ||
                            (obj.optJSONArray("loudness")?.length() ?: 0) > 0),
                    loudnessAnalyzed = obj.optBoolean("loudnessAnalyzed", false)
                )
                memoryCache[item.songId] = item
                migrated.add(item)
            }
            if (migrated.isNotEmpty()) {
                dbHelper.insertAll(migrated)
                try {
                    cacheFile.delete()
                    tempCacheFile.delete()
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    private fun readBeatSections(array: JSONArray?): List<BeatSection> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.getJSONObject(index)
            val bpm = obj.getDouble("bpm").toFloat()
            val confidence = obj.getDouble("confidence").toFloat()
            val start = obj.getLong("start")
            val end = obj.getLong("end")
            if (!bpm.isFinite() || bpm <= 0 || !confidence.isFinite() || end <= start) null
            else {
                val times = obj.getJSONArray("times")
                BeatSection(start, end, bpm, confidence.coerceIn(0f, 1f),
                    (0 until times.length()).map { times.getLong(it) }.filter { it in start..end }.distinct().sorted())
            }
        }
    }

    private fun readVocalSections(array: JSONArray?): List<VocalSection> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.getJSONObject(index)
            val score = obj.getDouble("score").toFloat()
            val start = obj.getLong("start")
            val end = obj.getLong("end")
            if (!score.isFinite() || end <= start) null else VocalSection(start, end, score.coerceIn(0f, 1f))
        }
    }

    private fun readLoudnessSections(array: JSONArray?): List<LoudnessSection> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.getJSONObject(index)
            val lufs = obj.getDouble("lufs").toFloat()
            val peak = obj.getDouble("peak").toFloat()
            val start = obj.getLong("start")
            val end = obj.getLong("end")
            if (!lufs.isFinite() || !peak.isFinite() || peak <= 0f || end <= start) null
            else LoudnessSection(start, end, lufs, peak)
        }
    }

    /**
     * Saves the individual track analysis to local SQLite storage in O(1) time.
     */
    private fun saveTrackToDisk(analysis: TrackAnalysis) {
        saveChannel.trySend(SaveRequest.Track(analysis))
    }
}

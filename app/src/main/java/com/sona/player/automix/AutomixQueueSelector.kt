package com.sona.player.automix

import com.sona.player.data.model.Song
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Builds a greedy queue chain using track compatibility and predicted quality of each actual plan.
 * Each link inspects up to 25 upcoming candidates; analysis and planning use cached audio features.
 */
object AutomixQueueSelector {

    data class MatchResult(
        val candidateIndexInQueue: Int,
        val song: Song,
        val analysis: TrackAnalysis,
        val matchScorePercent: Int,
        val outgoingTempoRatio: Float, // Clamped to [0.94f .. 1.06f]
        val incomingTempoRatio: Float, // Clamped to [0.94f .. 1.06f]
        val transitionTool: AutomixTransitionTool
    )

    fun findBestNextTrack(
        currentSong: Song,
        currentAnalysis: TrackAnalysis,
        queue: List<Song>,
        currentIndex: Int,
        analysisProvider: (Long) -> TrackAnalysis?,
        mode: AutomixMode = AutomixMode.AUTO_DJ,
        entryPositionMs: Long = 0L,
        canSelectCandidate: (Int) -> Boolean = { true },
        preferences: AutomixPreferences = AutomixPreferences(),
        session: SmartShuffleSession = SmartShuffleSession(),
        previousTool: AutomixTransitionTool? = null
    ): MatchResult? {
        if (currentIndex < 0 || currentIndex + 1 >= queue.size) return null

        val nearArtists = HashSet<String>(2)
        for (i in (currentIndex - 2).coerceAtLeast(0) until currentIndex) {
            normalizeArtist(queue.getOrNull(i)?.artist)?.let { nearArtists.add(it) }
        }
        val olderArtists = HashSet<String>(3)
        for (i in (currentIndex - 5).coerceAtLeast(0) until (currentIndex - 2).coerceAtLeast(0)) {
            normalizeArtist(queue.getOrNull(i)?.artist)?.let { olderArtists.add(it) }
        }
        val currentAlbum = normalizeAlbum(currentSong.album)
        val recentAlbums = HashSet<String>(3)
        for (i in (currentIndex - 3).coerceAtLeast(0) until currentIndex) {
            normalizeAlbum(queue.getOrNull(i)?.album)?.let { recentAlbums.add(it) }
        }
        val recentRecordings = (maxOf(0, currentIndex - 7)..currentIndex)
            .mapNotNull { recordingKey(queue[it]) }.toHashSet()
        val currentArtist = normalizeArtist(currentSong.artist)
        val currentBpm = localBpm(currentAnalysis, currentAnalysis.mixOutMs)

        data class ScoredCandidate(
            val index: Int,
            val song: Song,
            val analysis: TrackAnalysis,
            val rawScore: Float,
            val selectionScore: Float
        )

        val candidates = ArrayList<ScoredCandidate>()
        // Inspect up to 150 upcoming candidates: 30 nearest + 120 stratified with deterministic jitter.
        val remainingCount = queue.size - 1 - currentIndex
        val candidateIndices = if (remainingCount <= MAX_CANDIDATES) {
            ((currentIndex + 1) until queue.size).toList()
        } else {
            val nearEnd = currentIndex + NEAR_CANDIDATES
            val tailStart = nearEnd + 1
            val tailCount = queue.size - tailStart
            val sampleCount = MAX_CANDIDATES - NEAR_CANDIDATES
            val baseSeed = currentSong.id * 31L + currentIndex * 17L + session.seed
            val tailSample = (0 until sampleCount).map { k ->
                val stratumStart = (k.toLong() * tailCount) / sampleCount
                val stratumEnd = ((k + 1).toLong() * tailCount) / sampleCount
                val width = (stratumEnd - stratumStart).coerceAtLeast(1L)
                val h = (baseSeed + k * 0x9e3779b9L).let { (it xor (it ushr 32)).toInt() }
                val offset = Math.floorMod(h, width.toInt())
                (tailStart + stratumStart + offset).toInt().coerceAtMost(queue.lastIndex)
            }.distinct()
            ((currentIndex + 1)..nearEnd).toList() + tailSample
        }
        for (idx in candidateIndices) {
            val candidate = queue[idx]
            if (candidate.id == currentSong.id || !canSelectCandidate(idx)) continue

            val candidateAnalysis = analysisProvider(candidate.id) ?: continue
            val rawScore = computeCompatibilityScore(currentAnalysis, candidateAnalysis, currentBpm, preferences)
            val candidateArtist = normalizeArtist(candidate.artist)
            val artistPenalty = if (preferences.avoidRepeatArtists) when {
                candidateArtist != null && candidateArtist == currentArtist -> 0.18f
                candidateArtist != null && candidateArtist in nearArtists -> 0.10f
                candidateArtist != null && candidateArtist in olderArtists -> 0.05f
                else -> 0f
            } else 0f
            val candidateAlbum = normalizeAlbum(candidate.album)
            val albumPenalty = if (preferences.avoidRepeatArtists) when {
                candidateAlbum != null && candidateAlbum == currentAlbum -> 0.08f
                candidateAlbum != null && candidateAlbum in recentAlbums -> 0.04f
                else -> 0f
            } else 0f
            val recentPenalty = if (preferences.avoidRepeatArtists && candidate.id in session.recentlyPlayedIds) 0.12f else 0f
            val duplicatePenalty = if (preferences.avoidRepeatArtists && recordingKey(candidate) in recentRecordings) 0.25f else 0f
            val rawWeight = when (preferences.queueBalance) {
                QueueBalance.TRANSITIONS -> 0.30f
                QueueBalance.BALANCED -> 0.40f
                QueueBalance.VARIETY -> 0.50f
            }
            val selectionScore = rawScore * rawWeight - artistPenalty - albumPenalty - recentPenalty - duplicatePenalty
            candidates += ScoredCandidate(idx, candidate, candidateAnalysis, rawScore, selectionScore)
        }

        val plannedCandidates = candidates
            .sortedWith(compareByDescending<ScoredCandidate> { it.selectionScore }.thenBy { it.song.id })
            .take(6)
            .map { candidate ->
                val plan = TransitionPlanner.plan(currentAnalysis, candidate.analysis, mode, entryPositionMs = entryPositionMs, preferences = preferences, previousTool = previousTool)
                val quality = TransitionQualityEvaluator.evaluate(currentAnalysis, candidate.analysis, plan, preferences)
                val confidence = quality.confidencePercent / 100f
                val planScore = quality.scorePercent / 100f * (0.65f + confidence * 0.35f)
                val lookaheadBonus = if (candidates.size > 1) {
                    val candOutBpm = localBpm(candidate.analysis, candidate.analysis.mixOutMs)
                    val bestContinuation = candidates.asSequence()
                        .filter { it.index != candidate.index }
                        .maxOfOrNull { other ->
                            computeCompatibilityScore(candidate.analysis, other.analysis, candOutBpm, preferences)
                        }
                    if (bestContinuation != null) (bestContinuation - 0.5f) * 0.12f else 0f
                } else 0f
                val planWeight = when (preferences.queueBalance) {
                    QueueBalance.TRANSITIONS -> 0.70f
                    QueueBalance.BALANCED -> 0.60f
                    QueueBalance.VARIETY -> 0.50f
                }
                candidate.copy(selectionScore = candidate.selectionScore + planScore * planWeight + lookaheadBonus)
            }
        val chosen = if (plannedCandidates.isNotEmpty()) {
            val maxSel = plannedCandidates.maxOf { it.selectionScore }
            val (poolDelta, poolLimit) = when (preferences.queueBalance) {
                QueueBalance.TRANSITIONS -> 0.015f to 2
                QueueBalance.BALANCED -> 0.045f to 4
                QueueBalance.VARIETY -> 0.09f to 6
            }
            // Keep top candidates within poolDelta of the best score and pick deterministically
            // using the current song & queue context to prevent greedy loops while keeping previews stable.
            val topPool = plannedCandidates
                .filter { it.selectionScore >= maxSel - poolDelta }
                .sortedWith(compareByDescending<ScoredCandidate> { it.selectionScore }.thenBy { it.song.id })
                .take(poolLimit)
            val seed = (currentSong.id * 31L + currentIndex * 17L + session.seed).let { (it xor (it ushr 32)).toInt() }
            val pickIdx = Math.floorMod(seed, topPool.size)
            topPool[pickIdx]
        } else null

        val bestIndex = chosen?.index ?: (currentIndex + 1)
        val chosenSong = chosen?.song ?: queue[bestIndex]
        val chosenAnalysis = chosen?.analysis ?: analysisProvider(chosenSong.id) ?: return null
        val finalScore = chosen?.rawScore ?: computeCompatibilityScore(currentAnalysis, chosenAnalysis, preferences = preferences)

        val plan = TransitionPlanner.plan(currentAnalysis, chosenAnalysis, mode, entryPositionMs = entryPositionMs, preferences = preferences, previousTool = previousTool)

        return MatchResult(
            candidateIndexInQueue = bestIndex,
            song = chosenSong,
            analysis = chosenAnalysis,
            matchScorePercent = (finalScore * 100f).roundToInt().coerceIn(0, 100),
            outgoingTempoRatio = plan.outgoingTempoRatio,
            incomingTempoRatio = plan.incomingTempoRatio,
            transitionTool = plan.tool
        )
    }

    /** Greedy chain over cached analyses. Locked adjacencies move as indivisible blocks. */
    fun buildSmartQueue(
        queue: List<Song>, currentIndex: Int, analysisProvider: (Long) -> TrackAnalysis?,
        lockedNextForSongIds: Set<Long> = emptySet(), mode: AutomixMode = AutomixMode.AUTO_DJ,
        entryPositionMs: Long = 0L,
        maxLinks: Int = Int.MAX_VALUE,
        onMove: (fromIndex: Int, toIndex: Int, count: Int) -> Unit = { _, _, _ -> },
        preferences: AutomixPreferences = AutomixPreferences(),
        session: SmartShuffleSession = SmartShuffleSession(),
        initialPreviousTool: AutomixTransitionTool? = null
    ): List<Song> {
        if (currentIndex !in queue.indices || maxLinks <= 0) return queue
        val result = queue.toMutableList()
        var entry = entryPositionMs
        var previousTool: AutomixTransitionTool? = initialPreviousTool
        val endExclusive = (currentIndex.toLong() + maxLinks).coerceAtMost(result.lastIndex.toLong()).toInt()
        for (index in currentIndex until endExclusive) {
            val current = result[index]
            val analysis = analysisProvider(current.id)
            if (analysis != null && current.id !in lockedNextForSongIds) {
                val match = findBestNextTrack(current, analysis, result, index, analysisProvider,
                    mode, entry, canSelectCandidate = { candidate ->
                        result[candidate - 1].id !in lockedNextForSongIds
                    }, preferences = preferences, session = session, previousTool = previousTool)
                if (match != null && match.candidateIndexInQueue != index + 1) {
                    val start = match.candidateIndexInQueue
                    var end = start
                    while (end < result.lastIndex && result[end].id in lockedNextForSongIds) end++
                    val block = result.subList(start, end + 1).toList()
                    result.subList(start, end + 1).clear()
                    result.addAll(index + 1, block)
                    onMove(start, index + 1, block.size)
                }
            }
            val next = analysisProvider(result[index + 1].id)
            if (analysis != null && next != null) {
                val linkPlan = TransitionPlanner.plan(analysis, next, mode, entryPositionMs = entry,
                    preferences = preferences, previousTool = previousTool)
                entry = linkPlan.cueInMs
                previousTool = linkPlan.tool
            } else {
                entry = 0L
                previousTool = null
            }
        }
        return result
    }

    private val versionSuffix = Regex("\\s*[\\(\\[].*?[\\)\\]]")
    private val featuredSuffix = Regex("\\s+(?:feat\\.?|ft\\.?|featuring|with|x)\\s+.*|\\s*[,&;].*")

    internal fun recordingKey(song: Song): String? {
        val artist = normalizeArtist(song.artist) ?: return null
        val title = (song.title as String?)?.lowercase(java.util.Locale.ROOT)
            ?.replace(versionSuffix, "")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return "$artist\u0000$title"
    }

    internal fun normalizeArtist(artist: String?): String? {
        val cleaned = artist?.trim()?.lowercase(java.util.Locale.ROOT)
            ?.replace(featuredSuffix, "")?.trim() ?: return null
        if (cleaned.isEmpty() || cleaned == "<unknown>" || cleaned == "unknown artist" || cleaned == "various artists") {
            return null
        }
        return cleaned
    }

    internal fun normalizeAlbum(album: String?): String? {
        val cleaned = album?.trim()?.lowercase(java.util.Locale.ROOT) ?: return null
        if (cleaned.isEmpty() || cleaned == "<unknown>" || cleaned == "unknown album") {
            return null
        }
        return cleaned
    }

    internal fun isMetricalHarmonicOutlier(sectionBpm: Float, trackBpm: Float): Boolean {
        if (!sectionBpm.isFinite() || !trackBpm.isFinite() || sectionBpm <= 0f || trackBpm <= 0f) return false
        val ratio = sectionBpm / trackBpm
        return abs(ratio - 2f / 3f) <= 0.05f ||
            abs(ratio - 3f / 4f) <= 0.05f ||
            abs(ratio - 4f / 3f) <= 0.05f ||
            abs(ratio - 3f / 2f) <= 0.05f
    }

    /**
     * Tempo measured where the mix actually happens (outgoing exit / incoming entry), falling back
     * to the nearest confident beat section and finally the whole-track estimate.
     */
    internal fun localBpm(track: TrackAnalysis, positionMs: Long): Float {
        var bestInsideBpm: Float? = null
        var bestInsideConf = -1f
        var bestNearBpm: Float? = null
        var minDistance = Long.MAX_VALUE

        for (section in track.beatSections) {
            val bpm = section.bpm
            if (!bpm.isFinite() || bpm <= 0f) continue
            if (isMetricalHarmonicOutlier(bpm, track.bpm)) continue
            val conf = section.confidence
            if (conf >= 0.45f && positionMs in section.startMs..section.endMs) {
                if (conf > bestInsideConf) {
                    bestInsideConf = conf
                    bestInsideBpm = bpm
                }
            } else if (conf >= 0.65f) {
                val dist = minOf(abs(positionMs - section.startMs), abs(positionMs - section.endMs))
                if (dist <= 15_000L && dist < minDistance) {
                    minDistance = dist
                    bestNearBpm = bpm
                }
            }
        }
        return bestInsideBpm ?: bestNearBpm ?: track.bpm
    }

    private const val MAX_CANDIDATES = 150
    private const val NEAR_CANDIDATES = 30
    private const val TEMPO_WEIGHT = 0.58f
    private const val ENERGY_WEIGHT = 0.24f
    private const val KEY_WEIGHT = 0.18f
    private const val RHYTHM_WEIGHT = 0.08f
    private const val VOCAL_WEIGHT = 0.06f
    private const val DYNAMICS_WEIGHT = 0.06f
    private const val TIMBRE_WEIGHT = 0.12f

    private fun localBeatConfidence(track: TrackAnalysis, posMs: Long): Float? {
        var bestCovering: Float? = null
        var bestOverall: Float? = null
        for (section in track.beatSections) {
            val c = section.confidence
            if (bestOverall == null || c > bestOverall) bestOverall = c
            if (posMs in section.startMs..section.endMs && (bestCovering == null || c > bestCovering)) {
                bestCovering = c
            }
        }
        return bestCovering ?: bestOverall
    }

    private fun crestFactorDb(track: TrackAnalysis): Float? {
        var sum = 0.0
        var count = 0
        for (section in track.loudnessSections) {
            if (!section.lufs.isFinite() || section.lufs < -55f ||
                !section.samplePeak.isFinite() || section.samplePeak <= 0f
            ) continue
            sum += 20.0 * log10(section.samplePeak.toDouble()) - section.lufs
            count++
        }
        return if (count > 0) (sum / count).toFloat() else null
    }

    internal class PrecomputedTrack(
        val analysis: TrackAnalysis,
        val bpmOut: Float,
        val bpmIn: Float,
        val beatConfOut: Float?,
        val beatConfIn: Float?,
        val crestDb: Float?
    )

    internal fun precomputeTrack(analysis: TrackAnalysis): PrecomputedTrack = PrecomputedTrack(
        analysis = analysis,
        bpmOut = localBpm(analysis, analysis.mixOutMs),
        bpmIn = localBpm(analysis, analysis.cueInMs),
        beatConfOut = localBeatConfidence(analysis, analysis.mixOutMs),
        beatConfIn = localBeatConfidence(analysis, analysis.cueInMs),
        crestDb = crestFactorDb(analysis)
    )

    internal fun computeCompatibilityScore(
        current: PrecomputedTrack,
        candidate: PrecomputedTrack,
        preferences: AutomixPreferences = AutomixPreferences()
    ): Float = scoreCompatibility(
        current = current.analysis,
        candidate = candidate.analysis,
        bpmA = current.bpmOut,
        bpmB = candidate.bpmIn,
        confA = current.beatConfOut,
        confB = candidate.beatConfIn,
        crestA = current.crestDb,
        crestB = candidate.crestDb,
        preferences = preferences
    )

    fun computeCompatibilityScore(
        current: TrackAnalysis,
        candidate: TrackAnalysis,
        precomputedBpmA: Float? = null,
        preferences: AutomixPreferences = AutomixPreferences()
    ): Float {
        val bpmA = precomputedBpmA ?: localBpm(current, current.mixOutMs)
        val bpmB = localBpm(candidate, candidate.cueInMs)
        if (!bpmA.isFinite() || bpmA <= 0f || !bpmB.isFinite() || bpmB <= 0f) return 0.3f
        return scoreCompatibility(
            current = current,
            candidate = candidate,
            bpmA = bpmA,
            bpmB = bpmB,
            confA = localBeatConfidence(current, current.mixOutMs),
            confB = localBeatConfidence(candidate, candidate.cueInMs),
            crestA = crestFactorDb(current),
            crestB = crestFactorDb(candidate),
            preferences = preferences
        )
    }

    private fun scoreCompatibility(
        current: TrackAnalysis,
        candidate: TrackAnalysis,
        bpmA: Float,
        bpmB: Float,
        confA: Float?,
        confB: Float?,
        crestA: Float?,
        crestB: Float?,
        preferences: AutomixPreferences
    ): Float {
        if (!bpmA.isFinite() || bpmA <= 0f || !bpmB.isFinite() || bpmB <= 0f) return 0.3f

        // Compare direct BPM, double-time (2x), and half-time (0.5x)
        val diffDirect = abs(bpmA - bpmB) / bpmA
        val diffDouble = abs(bpmA - (bpmB * 2f)) / bpmA
        val diffHalf = abs(bpmA - (bpmB * 0.5f)) / bpmA

        val minRelBpmDiff = min(diffDirect, min(diffDouble, diffHalf))

        val tempoScore = when {
            minRelBpmDiff <= 0.04f -> 1.0f - (minRelBpmDiff / 0.04f) * 0.10f // 0.90 .. 1.00
            minRelBpmDiff <= 0.10f -> 0.90f - ((minRelBpmDiff - 0.04f) / 0.06f) * 0.25f // 0.65 .. 0.90
            minRelBpmDiff <= 0.22f -> 0.65f - ((minRelBpmDiff - 0.10f) / 0.12f) * 0.35f // 0.30 .. 0.65
            else -> 0.25f
        }

        val energyDiff = abs(current.energy - candidate.energy)
        val energyScore = (1.0f - energyDiff * 1.15f).coerceIn(0.20f, 1.0f)

        // Harmonic (Camelot) compatibility, weighted by how sure we are of both keys.
        // Unknown keys drop out of the score instead of counting as a clash.
        val keyA = current.musicalKey
        val keyB = candidate.musicalKey
        val keyWeight = if (preferences.harmonicMixingStrict && keyA != null && keyB != null) KEY_WEIGHT * minOf(keyA.confidence, keyB.confidence) else 0f
        val keyScore = if (keyA != null && keyB != null) MusicalKey.compatibility(keyA, keyB) else 0f

        val rhythmWeight = if (confA != null && confB != null) RHYTHM_WEIGHT else 0f
        val rhythmScore = if (confA != null && confB != null) (1f - abs(confA - confB)).coerceIn(0.2f, 1f) else 0f

        val vocA = current.vocalActivityRatio
        val vocB = candidate.vocalActivityRatio
        val vocalWeight = if (preferences.avoidVocalClash && vocA != null && vocB != null) VOCAL_WEIGHT else 0f
        val vocalScore = if (vocA != null && vocB != null) (1f - abs(vocA - vocB).toFloat()).coerceIn(0.3f, 1f) else 0f

        val dynamicsWeight = if (crestA != null && crestB != null) DYNAMICS_WEIGHT else 0f
        val dynamicsScore = if (crestA != null && crestB != null) (1f - abs(crestA - crestB) / 14f).coerceIn(0.25f, 1f) else 0f

        val timbreWeight = if (preferences.timbreMatching && current.hasTimbre && candidate.hasTimbre) TIMBRE_WEIGHT else 0f
        val timbreScore = if (current.hasTimbre && candidate.hasTimbre) {
            val timbreDist = 0.55f * abs(current.spectralCentroid - candidate.spectralCentroid) +
                0.45f * abs(current.spectralFlatness - candidate.spectralFlatness)
            (1f - timbreDist * 1.8f).coerceIn(0.15f, 1f)
        } else 0f

        val energyWeight = if (preferences.energyMatching) ENERGY_WEIGHT else 0f
        val totalWeight = TEMPO_WEIGHT + energyWeight + keyWeight + rhythmWeight + vocalWeight + dynamicsWeight + timbreWeight
        return ((tempoScore * TEMPO_WEIGHT +
            energyScore * energyWeight +
            keyScore * keyWeight +
            rhythmScore * rhythmWeight +
            vocalScore * vocalWeight +
            dynamicsScore * dynamicsWeight +
            timbreScore * timbreWeight) / totalWeight).coerceIn(0f, 1f)
    }

    /**
     * Automatically selects the best DJ Transition Toolset based on the acoustic relationship
     * between the outgoing and incoming tracks (BPM delta, 0.5x/2x harmonic ratio, energy lift/drop,
     * and rhythm confidence for live/drifting-tempo tracks).
     */
    fun selectOptimalTransitionTool(
        fromAnalysis: TrackAnalysis,
        toAnalysis: TrackAnalysis,
        outPositionMs: Long = fromAnalysis.mixOutMs,
        inPositionMs: Long = toAnalysis.cueInMs,
        preferences: AutomixPreferences = AutomixPreferences()
    ): AutomixTransitionTool {
        // Only fall back to a soft equal-power isolator morph when a track has explicitly
        // measured beat sections at the mix point (or overall) that show very unstable/drifting
        // tempo (< 0.35f confidence, e.g. rubato, live jazz, beatless ambient).
        fun localBeatConf(track: TrackAnalysis, posMs: Long): Float? {
            val covering = track.beatSections.filter { posMs in it.startMs..it.endMs }
            return if (covering.isNotEmpty()) covering.maxOf { it.confidence }
            else track.beatSections.maxOfOrNull { it.confidence }
        }
        val outBeatConf = localBeatConf(fromAnalysis, outPositionMs)
        val inBeatConf = localBeatConf(toAnalysis, inPositionMs)
        if ((outBeatConf != null && outBeatConf < 0.35f) ||
            (inBeatConf != null && inBeatConf < 0.35f)
        ) {
            return AutomixTransitionTool.SILKY_WARM_ISOLATOR
        }

        val bpmA = localBpm(fromAnalysis, outPositionMs)
        val bpmB = localBpm(toAnalysis, inPositionMs)
        val directDiff = abs(bpmA - bpmB) / bpmA.coerceAtLeast(1f)
        val halfDoubleDiff = min(abs(bpmA - bpmB * 2f), abs(bpmA - bpmB * 0.5f)) / bpmA.coerceAtLeast(1f)
        val outEnergy = LoudnessNormalizer.localEnergy(fromAnalysis, outPositionMs)
        val inEnergy = LoudnessNormalizer.localEnergy(toAnalysis, inPositionMs)
        val energyDelta = inEnergy - outEnergy

        val keyA = fromAnalysis.musicalKey
        val keyB = toAnalysis.musicalKey
        val harshKeyClash = preferences.harmonicMixingStrict &&
            keyA != null && keyB != null &&
            min(keyA.confidence, keyB.confidence) >= 0.55f &&
            MusicalKey.compatibility(keyA, keyB) <= 0.35f

        val style = preferences.transitionStylePreset
        return when {
            // 0. Vinyl Brake / Tape Stop when transitioning from high energy down to chill with wide tempo gap
            style != TransitionStylePreset.SMOOTH && outEnergy >= 0.65f && inEnergy <= 0.48f && directDiff > 0.15f ->
                AutomixTransitionTool.VINYL_BRAKE

            // 1. Half/Double-Time Harmonic Bridge when tracks are near 2x or 0.5x BPM
            halfDoubleDiff <= 0.06f && directDiff > 0.18f ->
                AutomixTransitionTool.HALF_DOUBLE_TIME_BRIDGE

            // 2. High-Pass Tension Riser + Echo Slam when jumping up in energy
            style != TransitionStylePreset.SMOOTH &&
                (energyDelta >= 0.12f || (energyDelta >= 0.05f && inEnergy >= 0.76f && bpmB >= 126f)) ->
                AutomixTransitionTool.HIGH_PASS_RISER_SLAM

            // 3. Resonant LPF + Stereo Echo Wash when dropping energy, bridging wider BPM gaps, or clashing keys
            energyDelta <= -0.12f || directDiff > 0.065f || harshKeyClash ->
                AutomixTransitionTool.FILTER_ECHO_WASH

            // 4. Warm 3-Band Isolator Morph for chill / slower melodic tracks
            outEnergy < 0.48f && inEnergy < 0.52f ->
                AutomixTransitionTool.SILKY_WARM_ISOLATOR

            // 5. Classic Club Bass Swap + Exponential LPF Sweep for matched-tempo grooves
            style == TransitionStylePreset.SMOOTH -> AutomixTransitionTool.SILKY_WARM_ISOLATOR
            else -> AutomixTransitionTool.BASS_SWAP_DROP
        }
    }

    /**
     * Builds a SavedTransition descriptor between two consecutive tracks in the queue.
     */
    fun buildSavedTransition(
        fromSongId: Long,
        toSongId: Long,
        fromAnalysis: TrackAnalysis,
        toAnalysis: TrackAnalysis,
        mode: AutomixMode = AutomixMode.CLASSIC_OUTRO,
        isCompleted: Boolean = false,
        entryPositionMs: Long = 0L,
        preferences: AutomixPreferences = AutomixPreferences(),
        override: CustomTransitionOverride? = null,
        previousTool: AutomixTransitionTool? = null
    ): SavedTransition {
        val rawScore = computeCompatibilityScore(fromAnalysis, toAnalysis, preferences = preferences)
        val scorePct = (rawScore * 100f).roundToInt().coerceIn(0, 100)
        val plan = TransitionPlanner.plan(fromAnalysis, toAnalysis, mode, entryPositionMs = entryPositionMs, preferences = preferences, previousTool = previousTool, override = override)
        val tool = plan.tool
        val syncPct = ((plan.incomingTempoRatio - 1.0f) * 100f).roundToInt()

        return SavedTransition(
            fromSongId = fromSongId,
            toSongId = toSongId,
            fromBpm = fromAnalysis.bpm,
            toBpm = toAnalysis.bpm,
            matchScorePercent = scorePct,
            overlapDurationMs = plan.durationMs,
            cueInMs = plan.cueInMs,
            transitionTool = tool,
            transitionStyle = "${tool.shortBadge} (${tool.toolsSummary})",
            tempoSyncPercent = syncPct,
            isCompleted = isCompleted,
            quality = plan.quality
        )
    }

    /**
     * Calculates pitch-preserving playback speed ratios (up to ±6%) so two tracks
     * lock BPM during the transition, then glide smoothly back to 1.0x.
     */
    fun computeTempoSyncRatios(
        bpmOut: Float,
        bpmIn: Float,
        maxShiftFraction: Float = 0.06f
    ): Pair<Float, Float> {
        val maxShift = maxShiftFraction.coerceIn(0f, 0.06f)
        if (maxShift <= 0f || bpmOut <= 0f || bpmIn <= 0f) return 1.0f to 1.0f

        val candidates = floatArrayOf(bpmIn, bpmIn * 2f, bpmIn * 0.5f)
        var closestEffectiveBpmIn = bpmIn
        var minDelta = Float.MAX_VALUE

        for (c in candidates) {
            val d = abs(bpmOut - c)
            if (d < minDelta) {
                minDelta = d
                closestEffectiveBpmIn = c
            }
        }

        val relDiff = minDelta / bpmOut
        // If BPMs are within 11%, lock them together (clamped to ±maxShift per deck)
        if (relDiff > 0.11f) {
            val nudge = min(0.025f, maxShift)
            val nudgeOut = if (closestEffectiveBpmIn > bpmOut) 1f + nudge else 1f - nudge
            val nudgeIn = if (bpmOut > closestEffectiveBpmIn) 1f + nudge else 1f - nudge
            return nudgeOut to nudgeIn
        }

        // Bias toward the already-playing outgoing deck to avoid an abrupt speed lurch
        val minRatio = 1f - maxShift
        val maxRatio = 1f + maxShift
        val targetMidBpm = bpmOut * 0.70f + closestEffectiveBpmIn * 0.30f
        val outRatio = (targetMidBpm / bpmOut).coerceIn(minRatio, maxRatio)
        val inRatio = (targetMidBpm / closestEffectiveBpmIn).coerceIn(minRatio, maxRatio)

        return outRatio to inRatio
    }
}

package com.sona.player.automix

import com.sona.player.R
import com.sona.player.data.model.Song
import kotlin.math.abs
import kotlin.math.min

/**
 * Curated DJ Vibe Presets for Sona's Automix Sets.
 */
enum class AutomixVibe(
    val id: String,
    val titleRes: Int,
    val subtitleRes: Int,
    val descriptionRes: Int
) {
    HIGH_ENERGY(
        id = "high_energy",
        titleRes = R.string.vibe_high_energy_title,
        subtitleRes = R.string.vibe_high_energy_sub,
        descriptionRes = R.string.vibe_high_energy_desc
    ),
    CHILL(
        id = "chill",
        titleRes = R.string.vibe_chill_title,
        subtitleRes = R.string.vibe_chill_sub,
        descriptionRes = R.string.vibe_chill_desc
    ),
    INSTRUMENTAL(
        id = "instrumental",
        titleRes = R.string.vibe_instrumental_title,
        subtitleRes = R.string.vibe_instrumental_sub,
        descriptionRes = R.string.vibe_instrumental_desc
    ),
    NIGHT_DRIVE(
        id = "night_drive",
        titleRes = R.string.vibe_night_drive_title,
        subtitleRes = R.string.vibe_night_drive_sub,
        descriptionRes = R.string.vibe_night_drive_desc
    ),
    ENERGY_ARC(
        id = "energy_arc",
        titleRes = R.string.vibe_energy_arc_title,
        subtitleRes = R.string.vibe_energy_arc_sub,
        descriptionRes = R.string.vibe_energy_arc_desc
    ),
    WORKOUT(
        id = "workout",
        titleRes = R.string.vibe_workout_title,
        subtitleRes = R.string.vibe_workout_sub,
        descriptionRes = R.string.vibe_workout_desc
    );

    companion object {
        fun fromId(id: String?): AutomixVibe? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

/**
 * Intelligent sequencing engine that creates seamless DJ playlists and mixes
 * using Sona's acoustic analysis database (BPM, Energy, Camelot Key, Vocals).
 */
object SmartMixGenerator {

    const val DEFAULT_TARGET_TRACKS = 50
    private const val MIN_RECOMMENDED_MATCHES = 15
    private const val MAX_SCORED_CANDIDATES = 200

    fun currentDayEpoch(): Long {
        return try {
            java.time.LocalDate.now().toEpochDay()
        } catch (_: Throwable) {
            System.currentTimeMillis() / 86_400_000L
        }
    }

    /**
     * Filters tracks in the library matching an [AutomixVibe] profile.
     */
    fun filterTracksForVibe(
        vibe: AutomixVibe,
        allSongs: List<Song>,
        analysisProvider: (Long) -> TrackAnalysis?
    ): List<Pair<Song, TrackAnalysis>> {
        val pairs = allSongs.mapNotNull { song ->
            val analysis = analysisProvider(song.id) ?: return@mapNotNull null
            song to analysis
        }

        val primary = pairs.filter { (song, analysis) -> matchesVibePrimary(vibe, song, analysis) }
        if (primary.size >= MIN_RECOMMENDED_MATCHES) {
            return primary
        }

        // Broaden slightly if user's library has fewer matching analyzed songs
        val fallback = pairs.filter { (song, analysis) -> matchesVibeFallback(vibe, song, analysis) }
        return if (fallback.isNotEmpty()) fallback else primary
    }

    private fun matchesVibePrimary(vibe: AutomixVibe, song: Song, analysis: TrackAnalysis): Boolean {
        return when (vibe) {
            AutomixVibe.HIGH_ENERGY -> {
                analysis.energy >= 0.65f || (analysis.bpm >= 120f && analysis.energy >= 0.52f)
            }
            AutomixVibe.CHILL -> {
                analysis.energy <= 0.45f && analysis.bpm <= 130f
            }
            AutomixVibe.INSTRUMENTAL -> {
                val vocalRatio = analysis.vocalActivityRatio
                val isTagInstrumental = isInstrumentalTitle(song.title)
                (vocalRatio != null && vocalRatio <= 0.15) || isTagInstrumental
            }
            AutomixVibe.NIGHT_DRIVE -> {
                analysis.bpm in 98f..132f && analysis.energy in 0.42f..0.78f
            }
            AutomixVibe.ENERGY_ARC -> {
                analysis.energy.isFinite() && analysis.energy in 0.15f..0.98f
            }
            AutomixVibe.WORKOUT -> {
                analysis.bpm in 125f..148f && analysis.energy >= 0.62f
            }
        }
    }

    private fun matchesVibeFallback(vibe: AutomixVibe, song: Song, analysis: TrackAnalysis): Boolean {
        return when (vibe) {
            AutomixVibe.HIGH_ENERGY -> {
                analysis.energy >= 0.55f || analysis.bpm >= 115f
            }
            AutomixVibe.CHILL -> {
                analysis.energy <= 0.52f
            }
            AutomixVibe.INSTRUMENTAL -> {
                val vocalRatio = analysis.vocalActivityRatio
                (vocalRatio != null && vocalRatio <= 0.28) || isInstrumentalTitle(song.title)
            }
            AutomixVibe.NIGHT_DRIVE -> {
                analysis.bpm in 90f..138f && analysis.energy in 0.35f..0.85f
            }
            AutomixVibe.ENERGY_ARC -> {
                analysis.energy.isFinite()
            }
            AutomixVibe.WORKOUT -> {
                analysis.bpm in 118f..155f && analysis.energy >= 0.50f
            }
        }
    }

    private fun isInstrumentalTitle(title: String): Boolean {
        val lower = title.lowercase()
        return lower.contains("instrumental") || lower.contains("karaoke") || lower.contains("dub mix") || lower.contains("ambient")
    }

    /**
     * Generates an optimal harmonic & tempo chain for an [AutomixVibe].
     */
    fun generateVibeMix(
        vibe: AutomixVibe,
        allSongs: List<Song>,
        analysisProvider: (Long) -> TrackAnalysis?,
        playStats: Map<Long, Int> = emptyMap(),
        maxTracks: Int = DEFAULT_TARGET_TRACKS,
        dayEpoch: Long = currentDayEpoch(),
        preferences: AutomixPreferences = AutomixPreferences()
    ): List<Song> {
        val matchingPool = filterTracksForVibe(vibe, allSongs, analysisProvider)
        if (matchingPool.isEmpty()) return emptyList()
        if (matchingPool.size == 1) return listOf(matchingPool.first().first)

        val targetStarterEnergy = when (vibe) {
            AutomixVibe.CHILL -> 0.35f
            AutomixVibe.HIGH_ENERGY -> 0.75f
            AutomixVibe.NIGHT_DRIVE -> 0.58f
            AutomixVibe.INSTRUMENTAL -> 0.50f
            AutomixVibe.ENERGY_ARC -> 0.34f
            AutomixVibe.WORKOUT -> 0.78f
        }
        // Select the best anchor song (prefer popular / well-analyzed track with typical vibe tempo)
        val sortedCandidates = matchingPool.map { pair ->
            val (song, analysis) = pair
            val plays = playStats[song.id] ?: 0
            val conf = if (analysis.isComplete) 1f else 0.5f
            val baseScore = plays * 2f + conf + (1f - abs(analysis.energy - targetStarterEnergy))
            pair to baseScore
        }.sortedWith(compareByDescending<Pair<Pair<Song, TrackAnalysis>, Float>> { it.second }.thenBy { it.first.first.id })

        val starter = if (dayEpoch != 0L) {
            val windowSize = min(sortedCandidates.size, 12)
            val seedHash = abs((dayEpoch * 31L + vibe.ordinal * 17L).hashCode())
            val index = seedHash % windowSize
            sortedCandidates[index].first
        } else {
            sortedCandidates.first().first
        }

        return chainTracks(starter, matchingPool, playStats, maxTracks, dayEpoch, preferences, vibe)
    }

    /**
     * Generates an optimal harmonic & tempo chain starting from a [seedSong].
     */
    fun generateSeedMix(
        seedSong: Song,
        allSongs: List<Song>,
        analysisProvider: (Long) -> TrackAnalysis?,
        playStats: Map<Long, Int> = emptyMap(),
        maxTracks: Int = DEFAULT_TARGET_TRACKS,
        dayEpoch: Long = 0L,
        preferences: AutomixPreferences = AutomixPreferences()
    ): List<Song> {
        val seedAnalysis = analysisProvider(seedSong.id)
            ?: TrackAnalysis(
                songId = seedSong.id,
                bpm = 120f,
                energy = 0.5f,
                cueInMs = 0L,
                mixOutMs = (seedSong.durationMs * 0.85f).toLong(),
                crossfadeDurationMs = 10_000L,
                durationMs = seedSong.durationMs
            )

        val candidatePool = allSongs.mapNotNull { song ->
            val analysis = analysisProvider(song.id) ?: return@mapNotNull null
            song to analysis
        }

        return chainTracks(seedSong to seedAnalysis, candidatePool, playStats, maxTracks, dayEpoch, preferences)
    }

    /**
     * Sequences tracks into a seamless Harmonic & Tempo Chain using Sona's
     * Camelot key wheel distance, BPM proximity ratios, and artist diversity penalty.
     */
    fun chainTracks(
        anchor: Pair<Song, TrackAnalysis>,
        pool: List<Pair<Song, TrackAnalysis>>,
        playStats: Map<Long, Int> = emptyMap(),
        maxTracks: Int = DEFAULT_TARGET_TRACKS,
        dayEpoch: Long = 0L,
        preferences: AutomixPreferences = AutomixPreferences(),
        vibe: AutomixVibe? = null
    ): List<Song> {
        val resultSongs = mutableListOf<Song>()
        val resultPrecomputed = mutableListOf<AutomixQueueSelector.PrecomputedTrack>()

        val anchorPrecomputed = AutomixQueueSelector.precomputeTrack(anchor.second)
        resultSongs.add(anchor.first)
        resultPrecomputed.add(anchorPrecomputed)

        val remaining = pool.filter { it.first.id != anchor.first.id }.map { (song, analysis) ->
            Candidate(
                song = song,
                precomputed = AutomixQueueSelector.precomputeTrack(analysis),
                artist = AutomixQueueSelector.normalizeArtist(song.artist),
                album = AutomixQueueSelector.normalizeAlbum(song.album),
                recordingKey = AutomixQueueSelector.recordingKey(song),
                playScore = (min(playStats[song.id] ?: 0, 20) / 20f) * 0.06f,
                dailyJitter = if (dayEpoch != 0L) {
                    val hash = abs((song.id xor (dayEpoch * 2654435761L)).hashCode()) % 1000
                    (hash / 1000f - 0.5f) * 0.08f
                } else 0f
            )
        }.toMutableList()
        val recentArtists = ArrayDeque<String>()
        var currentArtist = AutomixQueueSelector.normalizeArtist(anchor.first.artist)
        currentArtist?.let { recentArtists.addLast(it) }
        val recentAlbums = ArrayDeque<String>()
        AutomixQueueSelector.normalizeAlbum(anchor.first.album)?.let { recentAlbums.addLast(it) }
        val recentRecordings = ArrayDeque<String>()
        AutomixQueueSelector.recordingKey(anchor.first)?.let { recentRecordings.addLast(it) }

        val targetTotal = min(maxTracks, pool.size).coerceAtLeast(2)

        while (remaining.isNotEmpty() && resultSongs.size < maxTracks) {
            val currentPrecomputed = resultPrecomputed.last()
            val currentAnalysis = currentPrecomputed.analysis
            val position = resultSongs.size

            val energyTarget = when (vibe) {
                AutomixVibe.HIGH_ENERGY -> (0.65f + 0.18f * kotlin.math.sin(position * Math.PI / 6.0)).toFloat()
                AutomixVibe.NIGHT_DRIVE -> (0.55f + 0.15f * kotlin.math.sin(position * Math.PI / 6.0)).toFloat()
                AutomixVibe.ENERGY_ARC -> {
                    val progress = (position.toFloat() / (targetTotal - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                    when {
                        progress < 0.30f -> 0.32f + (progress / 0.30f) * 0.44f
                        progress <= 0.72f -> 0.76f + 0.12f * kotlin.math.sin(((progress - 0.30f) / 0.42f) * Math.PI).toFloat()
                        else -> 0.76f - ((progress - 0.72f) / 0.28f) * 0.44f
                    }
                }
                AutomixVibe.WORKOUT -> (0.78f + 0.08f * kotlin.math.sin(position * Math.PI / 6.0)).toFloat()
                else -> null
            }

            val arcWeight = if (vibe == AutomixVibe.ENERGY_ARC) 0.22f else 0.06f

            val scoredIndices = if (remaining.size <= MAX_SCORED_CANDIDATES) {
                IntArray(remaining.size) { it }
            } else {
                val offset = abs((currentAnalysis.songId xor (dayEpoch * 31L + position * 17L)).hashCode()) % remaining.size
                IntArray(MAX_SCORED_CANDIDATES) { k ->
                    (offset + (k.toLong() * remaining.size / MAX_SCORED_CANDIDATES).toInt()) % remaining.size
                }
            }

            val immediateScores = scoredIndices.map { i ->
                val cand = remaining[i]
                val compatScore = AutomixQueueSelector.computeCompatibilityScore(
                    currentPrecomputed, cand.precomputed, preferences = preferences
                )

                val artistPenalty = if (preferences.avoidRepeatArtists) when {
                    cand.artist != null && cand.artist == currentArtist -> 0.28f
                    cand.artist != null && cand.artist in recentArtists -> 0.12f
                    else -> 0f
                } else 0f
                val albumPenalty = if (preferences.avoidRepeatArtists && cand.album != null && cand.album in recentAlbums) 0.06f else 0f
                val duplicatePenalty = if (preferences.avoidRepeatArtists && cand.recordingKey != null && cand.recordingKey in recentRecordings) 0.25f else 0f

                val arcPenalty = if (energyTarget != null) arcWeight * abs(cand.precomputed.analysis.energy - energyTarget) else 0f

                i to (compatScore + cand.playScore - artistPenalty - albumPenalty - duplicatePenalty - arcPenalty + cand.dailyJitter)
            }

            val bestIndex = if (scoredIndices.size > 2) {
                immediateScores.sortedByDescending { it.second }.take(6).maxByOrNull { (idx, baseScore) ->
                    val candPrecomputed = remaining[idx].precomputed
                    var maxFollowUp = 0f
                    for (j in scoredIndices) {
                        if (j == idx) continue
                        val s = AutomixQueueSelector.computeCompatibilityScore(
                            candPrecomputed, remaining[j].precomputed, preferences = preferences
                        )
                        if (s > maxFollowUp) maxFollowUp = s
                    }
                    baseScore + 0.12f * maxFollowUp
                }?.first ?: -1
            } else {
                immediateScores.maxByOrNull { it.second }?.first ?: -1
            }

            if (bestIndex >= 0) {
                val chosen = remaining.removeAt(bestIndex)
                resultSongs.add(chosen.song)
                resultPrecomputed.add(chosen.precomputed)
                currentArtist = chosen.artist
                chosen.artist?.let {
                    if (recentArtists.size >= 3) recentArtists.removeFirst()
                    recentArtists.addLast(it)
                }
                chosen.album?.let {
                    if (recentAlbums.size >= 2) recentAlbums.removeFirst()
                    recentAlbums.addLast(it)
                }
                chosen.recordingKey?.let {
                    if (recentRecordings.size >= 8) recentRecordings.removeFirst()
                    recentRecordings.addLast(it)
                }
            } else {
                break
            }
        }

        return resultSongs
    }

    private class Candidate(
        val song: Song,
        val precomputed: AutomixQueueSelector.PrecomputedTrack,
        val artist: String?,
        val album: String?,
        val recordingKey: String?,
        val playScore: Float,
        val dailyJitter: Float
    )
}

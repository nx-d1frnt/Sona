package com.sona.player.automix

import com.sona.player.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartMixGeneratorTest {

    private fun mockSong(
        id: Long,
        title: String,
        artist: String,
        durationMs: Long = 200_000L,
        album: String = "Album $id"
    ): Song {
        val cls = Class.forName("sun.misc.Unsafe")
        val unsafe = cls.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val song = cls.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Song::class.java) as Song
        val fields = mapOf(
            "id" to id,
            "title" to title,
            "artist" to artist,
            "album" to album,
            "durationMs" to durationMs
        )
        for ((name, value) in fields) {
            Song::class.java.getDeclaredField(name).apply {
                isAccessible = true
                set(song, value)
            }
        }
        return song
    }

    private fun mockAnalysis(
        songId: Long,
        bpm: Float,
        energy: Float,
        keyIndex: Int = 0, // C major
        vocalSections: List<VocalSection> = emptyList()
    ): TrackAnalysis {
        return TrackAnalysis(
            songId = songId,
            bpm = bpm,
            energy = energy,
            cueInMs = 0L,
            mixOutMs = 180_000L,
            crossfadeDurationMs = 10_000L,
            durationMs = 200_000L,
            keyIndex = keyIndex,
            keyConfidence = 0.9f,
            keyAnalyzed = true,
            featureAnalysisAttempted = true,
            loudnessAnalyzed = true,
            vocalSections = vocalSections
        )
    }

    @Test
    fun testVibeFilteringHighEnergy() {
        val s1 = mockSong(1L, "Energy Track", "Artist A")
        val s2 = mockSong(2L, "Chill Track", "Artist B")
        val a1 = mockAnalysis(1L, bpm = 128f, energy = 0.85f)
        val a2 = mockAnalysis(2L, bpm = 85f, energy = 0.3f)

        val analyses = mapOf(1L to a1, 2L to a2)
        val filtered = SmartMixGenerator.filterTracksForVibe(
            AutomixVibe.HIGH_ENERGY,
            listOf(s1, s2)
        ) { analyses[it] }

        assertEquals(1, filtered.size)
        assertEquals(1L, filtered.first().first.id)
    }

    @Test
    fun testVibeFilteringChill() {
        val s1 = mockSong(1L, "Upbeat Song", "Artist A")
        val s2 = mockSong(2L, "Mellow Beats", "Artist B")
        val a1 = mockAnalysis(1L, bpm = 130f, energy = 0.8f)
        val a2 = mockAnalysis(2L, bpm = 90f, energy = 0.35f)

        val analyses = mapOf(1L to a1, 2L to a2)
        val filtered = SmartMixGenerator.filterTracksForVibe(
            AutomixVibe.CHILL,
            listOf(s1, s2)
        ) { analyses[it] }

        assertEquals(1, filtered.size)
        assertEquals(2L, filtered.first().first.id)
    }

    @Test
    fun testVibeFilteringInstrumental() {
        val s1 = mockSong(1L, "Vocal Hit", "Singer A")
        val s2 = mockSong(2L, "Pure Instrumental", "Producer B")
        // Vocal presence covering 60 seconds
        val a1 = mockAnalysis(1L, bpm = 120f, energy = 0.6f, vocalSections = listOf(VocalSection(10_000L, 70_000L, 0.85f)))
        // Very little vocals
        val a2 = mockAnalysis(2L, bpm = 120f, energy = 0.6f, vocalSections = listOf(VocalSection(10_000L, 15_000L, 0.4f)))

        val analyses = mapOf(1L to a1, 2L to a2)
        val filtered = SmartMixGenerator.filterTracksForVibe(
            AutomixVibe.INSTRUMENTAL,
            listOf(s1, s2)
        ) { analyses[it] }

        assertTrue(filtered.any { it.first.id == 2L })
    }

    @Test
    fun instrumentalFilteringUsesMeasuredCoverageAndExcludesUnknownVocals() {
        val songs = listOf(
            mockSong(1L, "Vocal Hit", "Singer"),
            mockSong(2L, "Quiet Track", "Producer"),
            mockSong(3L, "Unclassified Track", "Artist")
        )
        val analyses = mapOf(
            1L to mockAnalysis(1L, 120f, 0.6f,
                vocalSections = listOf(VocalSection(0, 10_000, 0.65f))),
            2L to mockAnalysis(2L, 120f, 0.6f,
                vocalSections = listOf(VocalSection(0, 10_000, 0.05f))),
            3L to mockAnalysis(3L, 120f, 0.6f)
        )
        val filtered = SmartMixGenerator.filterTracksForVibe(AutomixVibe.INSTRUMENTAL, songs) { analyses[it] }
        assertEquals(listOf(2L), filtered.map { it.first.id })
    }

    @Test
    fun testHarmonicChainingPrefersCompatibleKeysAndBpm() {
        val s1 = mockSong(1L, "Track 1", "Artist 1") // 124 BPM, C Major (0)
        val s2 = mockSong(2L, "Clashing Track", "Artist 2") // 160 BPM, F# Major (6)
        val s3 = mockSong(3L, "Compatible Track", "Artist 3") // 125 BPM, G Major (1) - 1 fifth away

        val a1 = mockAnalysis(1L, bpm = 124f, energy = 0.70f, keyIndex = 0)
        val a2 = mockAnalysis(2L, bpm = 160f, energy = 0.30f, keyIndex = 6)
        val a3 = mockAnalysis(3L, bpm = 125f, energy = 0.72f, keyIndex = 1)

        val pool = listOf(s1 to a1, s2 to a2, s3 to a3)
        val chain = SmartMixGenerator.chainTracks(s1 to a1, pool, maxTracks = 3)

        assertEquals(3, chain.size)
        assertEquals(1L, chain[0].id)
        // Compatible track (125 BPM, G major) should come before clashing track (160 BPM)
        assertEquals(3L, chain[1].id)
        assertEquals(2L, chain[2].id)
    }

    @Test
    fun testArtistVarietyPenalty() {
        val s1 = mockSong(1L, "Song 1", "Daft Punk")
        val s2 = mockSong(2L, "Song 2", "Daft Punk")
        val s3 = mockSong(3L, "Song 3", "Justice")

        // s2 and s3 have identical BPM and Key
        val a1 = mockAnalysis(1L, bpm = 126f, energy = 0.75f, keyIndex = 0)
        val a2 = mockAnalysis(2L, bpm = 126f, energy = 0.75f, keyIndex = 0)
        val a3 = mockAnalysis(3L, bpm = 126f, energy = 0.75f, keyIndex = 0)

        val pool = listOf(s1 to a1, s2 to a2, s3 to a3)
        val chain = SmartMixGenerator.chainTracks(s1 to a1, pool, maxTracks = 3)

        assertEquals(3, chain.size)
        assertEquals(1L, chain[0].id)
        // Justice (s3) should be chosen over second Daft Punk track (s2) due to artist variety penalty
        assertEquals(3L, chain[1].id)
        assertEquals(2L, chain[2].id)
    }

    @Test
    fun testGenerateSeedMixStartsAnchor() {
        val seed = mockSong(42L, "Seed Song", "Anchor Artist")
        val other1 = mockSong(1L, "Other 1", "Artist B")
        val other2 = mockSong(2L, "Other 2", "Artist C")

        val aSeed = mockAnalysis(42L, bpm = 120f, energy = 0.6f)
        val a1 = mockAnalysis(1L, bpm = 122f, energy = 0.62f)
        val a2 = mockAnalysis(2L, bpm = 124f, energy = 0.65f)

        val map = mapOf(42L to aSeed, 1L to a1, 2L to a2)
        val mix = SmartMixGenerator.generateSeedMix(seed, listOf(seed, other1, other2), { map[it] })

        assertEquals(3, mix.size)
        assertEquals(42L, mix.first().id)
    }

    @Test
    fun testPlaylistSizeConfigurable() {
        val songs = (1..60).map { mockSong(it.toLong(), "Track $it", "Artist $it") }
        val analyses = songs.associate { it.id to mockAnalysis(it.id, bpm = 125f, energy = 0.8f) }

        val mix25 = SmartMixGenerator.generateVibeMix(
            AutomixVibe.HIGH_ENERGY,
            songs,
            { analyses[it] },
            maxTracks = 25,
            dayEpoch = 0L
        )
        val mix50 = SmartMixGenerator.generateVibeMix(
            AutomixVibe.HIGH_ENERGY,
            songs,
            { analyses[it] },
            maxTracks = 50,
            dayEpoch = 0L
        )

        assertEquals(25, mix25.size)
        assertEquals(50, mix50.size)
    }

    @Test
    fun testDailyRotationProducesStableSameDayAndVariedNextDay() {
        val songs = (1..30).map { mockSong(it.toLong(), "Track $it", "Artist $it") }
        val analyses = songs.associate { it.id to mockAnalysis(it.id, bpm = 125f, energy = 0.8f) }

        // Day 1
        val day1MixA = SmartMixGenerator.generateVibeMix(
            AutomixVibe.HIGH_ENERGY,
            songs,
            { analyses[it] },
            maxTracks = 15,
            dayEpoch = 20000L
        )
        val day1MixB = SmartMixGenerator.generateVibeMix(
            AutomixVibe.HIGH_ENERGY,
            songs,
            { analyses[it] },
            maxTracks = 15,
            dayEpoch = 20000L
        )

        // Day 2
        val day2Mix = SmartMixGenerator.generateVibeMix(
            AutomixVibe.HIGH_ENERGY,
            songs,
            { analyses[it] },
            maxTracks = 15,
            dayEpoch = 20001L
        )

        // Stability on same day
        assertEquals(day1MixA.map { it.id }, day1MixB.map { it.id })

        // Variation across different days
        val day1Ids = day1MixA.map { it.id }
        val day2Ids = day2Mix.map { it.id }
        // Either starter track rotated or track order varied
        assertFalse("Day 1 and Day 2 should differ in starter track or sequence order", day1Ids == day2Ids)
    }

    @Test
    fun testFeaturedArtistAndAlternateVersionAreDeferred() {
        val s1 = mockSong(1L, "Midnight", "Daft Punk", album = "Album 1")
        val s2 = mockSong(2L, "Other Song", "Daft Punk feat. Julian Casablancas", album = "Album 2")
        val s3 = mockSong(3L, "Midnight (Radio Edit)", "Justice", album = "Album 3")
        val s4 = mockSong(4L, "Midnight (Live)", "Daft Punk", album = "Album 4")
        val s5 = mockSong(5L, "Fresh Track", "Breakbot", album = "Album 5")

        val analyses = listOf(s1, s2, s3, s4, s5).associate { it.id to mockAnalysis(it.id, bpm = 124f, energy = 0.7f) }
        val pool = listOf(s1, s2, s3, s4, s5).map { it to analyses[it.id]!! }
        val chain = SmartMixGenerator.chainTracks(s1 to analyses[1L]!!, pool, maxTracks = 5)
        // s5 (Breakbot) and s3 (Justice) should precede featured/duplicate Daft Punk tracks
        assertTrue(chain.indexOfFirst { it.id == 5L } < chain.indexOfFirst { it.id == 2L })
        assertTrue(chain.indexOfFirst { it.id == 3L } < chain.indexOfFirst { it.id == 4L })
    }

    @Test
    fun testTwoStepLookaheadAvoidsDeadEndTrack() {
        val s1 = mockSong(1L, "Start", "Artist 1")
        val deadEnd = mockSong(2L, "Dead End", "Artist 2") // matches s1 (120 BPM) well, but nobody else (175 BPM?) -> no, 120 matches s1, 145 doesn't match 175
        val bridge = mockSong(3L, "Bridge", "Artist 3")
        val next = mockSong(4L, "Follow Up", "Artist 4")
        // s1=120, deadEnd=115 (within 4.2% of 120), bridge=126 (5% of 120), next=128 (matches bridge closely, far from 115)
        val a1 = mockAnalysis(1L, bpm = 120f, energy = 0.7f, keyIndex = 0)
        val a2 = mockAnalysis(2L, bpm = 115f, energy = 0.65f, keyIndex = 0)
        val a3 = mockAnalysis(3L, bpm = 126f, energy = 0.7f, keyIndex = 0)
        val a4 = mockAnalysis(4L, bpm = 128f, energy = 0.7f, keyIndex = 0)
        val pool = listOf(s1 to a1, deadEnd to a2, bridge to a3, next to a4)
        val chain = SmartMixGenerator.chainTracks(s1 to a1, pool, maxTracks = 4)
        assertEquals(3L, chain[1].id)
    }

    @Test
    fun testWorkoutVibeFiltersHighTempoAndEnergy() {
        val songs = listOf(
            mockSong(1L, "Chill", "A1"),
            mockSong(2L, "Workout Bang", "A2"),
            mockSong(3L, "Mid Groove", "A3")
        )
        val analyses = mapOf(
            1L to mockAnalysis(1L, bpm = 92f, energy = 0.35f),
            2L to mockAnalysis(2L, bpm = 136f, energy = 0.82f),
            3L to mockAnalysis(3L, bpm = 112f, energy = 0.55f)
        )
        val filtered = SmartMixGenerator.filterTracksForVibe(AutomixVibe.WORKOUT, songs) { analyses[it] }
        assertEquals(listOf(2L), filtered.map { it.first.id })
    }

    @Test
    fun testEnergyArcBuildsFromWarmupToPeakAndCooldown() {
        val specs = listOf(
            1L to 0.32f, 2L to 0.36f, 3L to 0.55f, 4L to 0.82f, 5L to 0.88f, 6L to 0.84f, 7L to 0.52f, 8L to 0.33f
        )
        val songs = specs.map { (id, _) -> mockSong(id, "Track $id", "Artist $id") }
        val analyses = specs.associate { (id, energy) -> id to mockAnalysis(id, bpm = 124f, energy = energy) }
        val mix = SmartMixGenerator.generateVibeMix(
            vibe = AutomixVibe.ENERGY_ARC,
            allSongs = songs,
            analysisProvider = { analyses[it] },
            maxTracks = 8,
            dayEpoch = 0L
        )
        assertEquals(8, mix.size)
        val firstEnergy = analyses[mix.first().id]!!.energy
        val midEnergy = analyses[mix[mix.size / 2].id]!!.energy
        val lastEnergy = analyses[mix.last().id]!!.energy
        assertTrue("Expected peak ($midEnergy) > start ($firstEnergy)", midEnergy > firstEnergy)
        assertTrue("Expected peak ($midEnergy) > end ($lastEnergy)", midEnergy > lastEnergy)
    }

    @Test
    fun testLargePoolBoundedChainingIsFastAndDeterministic() {
        val songs = (1..2000).map { id ->
            mockSong(id.toLong(), "Track $id", "Artist ${id % 200}", album = "Album ${id % 300}")
        }
        val analyses = songs.associate { song ->
            val bpm = 95f + (song.id % 50).toFloat()
            val energy = 0.55f + ((song.id % 40) / 100f)
            song.id to mockAnalysis(song.id, bpm = bpm, energy = energy, keyIndex = (song.id % 12).toInt())
        }

        val startMs = System.currentTimeMillis()
        val mixA = SmartMixGenerator.generateVibeMix(
            vibe = AutomixVibe.HIGH_ENERGY,
            allSongs = songs,
            analysisProvider = { analyses[it] },
            maxTracks = 50,
            dayEpoch = 20000L
        )
        val elapsedMs = System.currentTimeMillis() - startMs

        val mixB = SmartMixGenerator.generateVibeMix(
            vibe = AutomixVibe.HIGH_ENERGY,
            allSongs = songs,
            analysisProvider = { analyses[it] },
            maxTracks = 50,
            dayEpoch = 20000L
        )

        assertEquals(50, mixA.size)
        assertEquals(50, mixA.map { it.id }.distinct().size)
        assertEquals(mixA.map { it.id }, mixB.map { it.id })
        assertTrue("Expected bounded chaining < 2000ms, took ${elapsedMs}ms", elapsedMs < 2000L)
    }
}

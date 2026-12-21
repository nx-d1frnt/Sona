package com.sona.player.automix

import com.sona.player.data.model.Song
import org.junit.Assert.*
import org.junit.Test

class SmartQueueQualityTest {
    private fun analysis(id: Long, bpm: Float = 120f) = TrackAnalysis(
        id, bpm, 0.7f, 0L, 285_000L, 11_000L, 300_000L,
        beatSections = listOf(BeatSection(0, 300_000, bpm, 0.95f,
            (0L..300_000L step (60_000 / bpm).toLong()).toList())),
        vocalSections = listOf(VocalSection(0, 300_000, 0.05f)))

    // Android Uri is unavailable in local JVM tests; only ID and artist are used by the selector.
    private fun song(id: Long): Song {
        val cls = Class.forName("sun.misc.Unsafe")
        val unsafe = cls.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val song = cls.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Song::class.java) as Song
        for ((name, value) in listOf("id" to id, "artist" to "Artist $id")) {
            Song::class.java.getDeclaredField(name).apply { isAccessible = true; set(song, value) }
        }
        return song
    }

    @Test fun qualityUsesActualWindowAndVocalEnvelope() {
        val a = analysis(1).copy(vocalSections = listOf(
            VocalSection(0, 280_000, 0.95f), VocalSection(280_000, 300_000, 0.05f)))
        val b = analysis(2).copy(vocalSections = listOf(VocalSection(0, 300_000, 0.95f)))
        val plan = TransitionPlan(AutomixTransitionTool.BASS_SWAP_DROP, 285_000, 0, 10_000)
        val clean = TransitionQualityEvaluator.evaluate(a, b, plan)
        val clash = TransitionQualityEvaluator.evaluate(a, b, plan.copy(mixOutMs = 100_000))
        assertTrue(clean.scorePercent > clash.scorePercent)
        val truncated = TransitionQualityEvaluator.evaluate(a, b, plan.copy(mixOutMs = 299_500))
        assertTrue(truncated.scorePercent < 20)
    }

    @Test fun missingAnalysisReducesConfidenceAndNeverBecomesPerfect() {
        val a = analysis(1)
        val b = analysis(2)
        val measured = TransitionPlanner.plan(a, b, AutomixMode.CLASSIC_OUTRO).quality!!
        val unknown = TransitionPlanner.plan(a.copy(beatSections = emptyList(), vocalSections = emptyList()),
            b.copy(beatSections = emptyList(), vocalSections = emptyList()), AutomixMode.CLASSIC_OUTRO).quality!!
        assertTrue(unknown.confidencePercent < measured.confidencePercent)
        assertTrue(unknown.scorePercent < 100)
    }

    @Test fun rankingPrefersSaferPlanForOtherwiseIdenticalTracks() {
        val queue = (1L..3L).map { song(it) }
        val a = analysis(1).copy(vocalSections = listOf(VocalSection(0, 300_000, 0.95f)))
        val clash = analysis(2).copy(vocalSections = listOf(VocalSection(0, 300_000, 0.95f)))
        val clean = analysis(3)
        val analyses = mapOf(1L to a, 2L to clash, 3L to clean)
        val match = AutomixQueueSelector.findBestNextTrack(queue[0], a, queue, 0, { analyses[it] })!!
        assertEquals(3L, match.song.id)
    }

    @Test fun savedQualityMatchesPlannedQualityAndEntry() {
        val a = analysis(1)
        val b = analysis(2, 160f)
        val plan = TransitionPlanner.plan(a, b, AutomixMode.AUTO_DJ, entryPositionMs = 175_000)
        val saved = AutomixQueueSelector.buildSavedTransition(1, 2, a, b, AutomixMode.AUTO_DJ,
            entryPositionMs = 175_000)
        assertEquals(plan.quality, saved.quality)
    }

    @Test fun chainsBeyondFirstPairAndPreservesHistoryAndEveryQueueItem() {
        val queue = (1L..7L).map { song(it) }
        val bpms = listOf(120f, 120f, 120f, 170f, 120f, 170f, 120f)
        val analyses = queue.mapIndexed { i, song -> song.id to analysis(song.id, bpms[i]) }.toMap()
        val ordered = AutomixQueueSelector.buildSmartQueue(queue, 1, { analyses[it] })
        assertEquals(queue.take(2), ordered.take(2))
        assertEquals(queue.map { it.id }.sorted(), ordered.map { it.id }.sorted())
        // Every link is selected in context, including links after the first selected pair.
        for (index in 1 until ordered.lastIndex) {
            val match = AutomixQueueSelector.findBestNextTrack(ordered[index], analyses[ordered[index].id]!!,
                ordered, index, { analyses[it] })!!
            assertEquals(ordered[index + 1].id, match.song.id)
        }
    }

    @Test fun lockedPairsStayTogetherEvenWhenMovedAsABlock() {
        val queue = (1L..7L).map { song(it) }
        val analyses = queue.associate { it.id to analysis(it.id, if (it.id == 3L) 170f else 120f) }
        val ordered = AutomixQueueSelector.buildSmartQueue(queue, 0, { analyses[it] }, setOf(1L, 4L, 5L))
        assertEquals(2L, ordered[1].id)
        val blockStart = ordered.indexOfFirst { it.id == 4L }
        assertEquals(listOf(4L, 5L, 6L), ordered.drop(blockStart).take(3).map { it.id })
        assertEquals(queue.size, ordered.size)
    }

    @Test fun partialCacheKeepsEveryTrackAndContinuesAfterUnknownTrack() {
        val queue = (1L..6L).map { song(it) }
        val analyses = queue.filter { it.id != 2L }.associate { it.id to analysis(it.id) }
        val ordered = AutomixQueueSelector.buildSmartQueue(queue, 0, { analyses[it] })
        assertEquals(queue.map { it.id }.sorted(), ordered.map { it.id }.sorted())
        assertEquals(queue, AutomixQueueSelector.buildSmartQueue(queue, -1, { analyses[it] }))
        assertEquals(queue, AutomixQueueSelector.buildSmartQueue(queue, 0, { null }))
    }
    @Test fun compatibilityScoreReusesBpmAndProducesIdenticalResults() {
        val a = analysis(1, 124f)
        val b = analysis(2, 126f)
        val defaultScore = AutomixQueueSelector.computeCompatibilityScore(a, b)
        val precomputedBpm = AutomixQueueSelector.localBpm(a, a.mixOutMs)
        val optimizedScore = AutomixQueueSelector.computeCompatibilityScore(a, b, precomputedBpm)
        assertEquals(defaultScore, optimizedScore, 0.0001f)
    }

    @Test fun firstBatchCostIsBoundedWithTenThousandTracks() {
        val queue = (1L..10_000L).map { song(it) }
        val analyses = queue.associate { it.id to analysis(it.id).copy(beatSections = emptyList(), vocalSections = emptyList()) }
        var reads = 0
        val started = System.nanoTime()
        val ordered = AutomixQueueSelector.buildSmartQueue(queue, 0, {
            reads++
            analyses[it]
        }, maxLinks = 8)
        val elapsed = (System.nanoTime() - started) / 1_000_000
        println("SMART 10000 tracks, first 8 links: ${elapsed}ms, $reads analysis lookups")
        assertTrue("Batch must not scan/plan the entire library: $reads", reads <= 8 * 155)
        assertEquals(queue.map { it.id }.sorted(), ordered.map { it.id }.sorted())
        assertEquals(queue[0], ordered[0])
    }

    @Test fun progressiveBatchesProduceSameChainAsSinglePass() {
        val queue = (1L..257L).map { song(it) }
        val analyses = queue.associate { it.id to analysis(it.id, 100f + (it.id % 5) * 10f)
            .copy(beatSections = emptyList(), vocalSections = emptyList()) }
        val expected = AutomixQueueSelector.buildSmartQueue(queue, 0, { analyses[it] })
        var actual = queue
        var entry = 0L
        var cursor = 0
        while (cursor < queue.lastIndex) {
            val count = minOf(if (cursor == 0) 1 else 8, queue.lastIndex - cursor)
            actual = AutomixQueueSelector.buildSmartQueue(actual, cursor, { analyses[it] },
                entryPositionMs = entry, maxLinks = count)
            for (index in cursor until cursor + count) {
                entry = TransitionPlanner.plan(analyses[actual[index].id]!!, analyses[actual[index + 1].id]!!,
                    AutomixMode.AUTO_DJ, entryPositionMs = entry).cueInMs
            }
            cursor += count
        }
        assertEquals(expected.map { it.id }, actual.map { it.id })
    }

    @Test fun emittedMediaMovesReproduceQueueIncludingLockedBlocks() {
        val queue = (1L..80L).map { song(it) }
        val analyses = queue.associate { it.id to analysis(it.id, if (it.id % 3 == 0L) 170f else 120f) }
        val deck = queue.toMutableList()
        val ordered = AutomixQueueSelector.buildSmartQueue(queue, 3, { analyses[it] },
            lockedNextForSongIds = setOf(8L, 9L, 10L), maxLinks = 8,
            onMove = { from, to, count ->
                val block = deck.subList(from, from + count).toList()
                deck.subList(from, from + count).clear()
                deck.addAll(to, block)
            })
        assertEquals(ordered.map { it.id }, deck.map { it.id })
        assertEquals(queue.take(4), ordered.take(4))
        val start = ordered.indexOfFirst { it.id == 8L }
        assertEquals(listOf(8L, 9L, 10L, 11L), ordered.drop(start).take(4).map { it.id })
    }

    @Test fun cancellationStopsLargeQueueBeforeTraversingTail() {
        val queue = (1L..10_000L).map { song(it) }
        var reads = 0
        try {
            AutomixQueueSelector.buildSmartQueue(queue, 0, {
                if (++reads == 50) throw java.util.concurrent.CancellationException("Stopped")
                null
            })
            fail("Expected cancellation")
        } catch (_: java.util.concurrent.CancellationException) {
            assertEquals(50, reads)
        }
        assertEquals(queue, AutomixQueueSelector.buildSmartQueue(queue, 0, { null }, maxLinks = 0))
    }

    @Test fun tailTimelineReplacementPreservesBufferedNextAndExcludesUnchangedEdges() {
        val before = (1L..2000L).map { song(it) }
        val after = before.toMutableList().apply { add(100, removeAt(124)) }
        val range = changedQueueRange(before, after, 99, 130)!!
        assertEquals(100..124, range)
        assertTrue(range.first > 1) // Upcoming item at index 1 keeps its existing buffer.
        val deck = before.toMutableList()
        deck.subList(range.first, range.last + 1).clear()
        deck.addAll(range.first, after.subList(range.first, range.last + 1))
        assertEquals(after, deck)
        assertNull(changedQueueRange(before, before, 0, before.size))
        assertNull(changedQueueRange(before, before, 0, 0))
    }

    @Test fun sessionSeedIsStableAndNewSessionsVaryNearTies() {
        val queue = (1L..7L).map { song(it) }
        val analyses = queue.associate { it.id to analysis(it.id) }
        fun selected(seed: Long) = AutomixQueueSelector.findBestNextTrack(queue[0], analyses[1L]!!,
            queue, 0, { analyses[it] }, session = SmartShuffleSession(seed))!!.song.id
        assertEquals(selected(1234L), selected(1234L))
        assertTrue((0L..7L).map(::selected).toSet().size > 1)
    }

    @Test fun recentPlayCooldownIsSoftAndNeverDropsSongs() {
        val queue = (1L..5L).map { song(it) }
        val analyses = queue.associate { it.id to analysis(it.id) }
        val session = SmartShuffleSession(123L, setOf(2L, 3L, 4L))
        val ordered = AutomixQueueSelector.buildSmartQueue(queue, 0, { analyses[it] }, session = session)
        assertEquals(5L, ordered[1].id)
        assertEquals(queue.map { it.id }.sorted(), ordered.map { it.id }.sorted())
        val allRecent = session.copy(recentlyPlayedIds = queue.map { it.id }.toSet())
        assertNotNull(AutomixQueueSelector.findBestNextTrack(queue[0], analyses[1L]!!, queue,
            0, { analyses[it] }, session = allRecent))
    }

    @Test fun alternateVersionIsDeferredWhenAnotherSongIsAvailable() {
        val queue = (1L..3L).map { song(it) }
        fun metadata(song: Song, field: String, value: String) {
            Song::class.java.getDeclaredField(field).apply { isAccessible = true; set(song, value) }
        }
        for (song in queue) metadata(song, "artist", "Artist")
        metadata(queue[0], "title", "Song Name")
        metadata(queue[1], "title", "Song Name (Remastered)")
        metadata(queue[2], "title", "Another Song")
        val analyses = queue.associate { it.id to analysis(it.id) }
        val match = AutomixQueueSelector.findBestNextTrack(queue[0], analyses[1L]!!, queue, 0, { analyses[it] })!!
        assertEquals(3L, match.song.id)
    }

    @Test fun sessionAndPreferencesProduceSameChainAcrossBatchesAndRespectLocks() {
        val queue = (1L..50L).map { song(it) }
        val analyses = queue.associate { it.id to analysis(it.id) }
        val session = SmartShuffleSession(9876L, setOf(2L, 7L, 12L))
        val preferences = AutomixPreferences(transitionDurationMs = 4000L, energyMatching = false)
        val locks = setOf(4L, 5L)
        val expected = AutomixQueueSelector.buildSmartQueue(queue, 0, { analyses[it] }, locks,
            preferences = preferences, session = session)
        var actual = queue
        var entry = 0L
        var cursor = 0
        while (cursor < actual.lastIndex) {
            val count = minOf(8, actual.lastIndex - cursor)
            actual = AutomixQueueSelector.buildSmartQueue(actual, cursor, { analyses[it] }, locks,
                entryPositionMs = entry, maxLinks = count, preferences = preferences, session = session)
            for (index in cursor until cursor + count) {
                entry = TransitionPlanner.plan(analyses[actual[index].id]!!, analyses[actual[index + 1].id]!!,
                    AutomixMode.AUTO_DJ, entryPositionMs = entry, preferences = preferences).cueInMs
            }
            cursor += count
        }
        assertEquals(expected, actual)
        assertEquals(queue.map { it.id }.sorted(), actual.map { it.id }.sorted())
        val lockedStart = actual.indexOfFirst { it.id == 4L }
        assertEquals(listOf(4L, 5L, 6L), actual.drop(lockedStart).take(3).map { it.id })
    }

    @Test fun featuredArtistAndSameAlbumAreDeferredWhenAlternativesExist() {
        fun songWithMeta(id: Long, artist: String, album: String): Song {
            val s = song(id)
            Song::class.java.getDeclaredField("artist").apply { isAccessible = true; set(s, artist) }
            Song::class.java.getDeclaredField("album").apply { isAccessible = true; set(s, album) }
            Song::class.java.getDeclaredField("title").apply { isAccessible = true; set(s, "Title $id") }
            return s
        }
        val queue = listOf(
            songWithMeta(1L, "Artist A", "Album 1"),
            songWithMeta(2L, "Artist A feat. Guest", "Album 2"),
            songWithMeta(3L, "Artist B", "Album 1"),
            songWithMeta(4L, "Artist C", "Album 3")
        )
        val analyses = queue.associate { it.id to analysis(it.id) }
        val match = AutomixQueueSelector.findBestNextTrack(queue[0], analyses[1L]!!, queue, 0, { analyses[it] })!!
        assertEquals(4L, match.song.id)
    }

    @Test fun stratifiedSamplingFindsDistantBetterTrackBeyondWindow25() {
        val queue = (1L..40L).map { song(it) }
        val analyses = queue.associate {
            val bpm = if (it.id == 1L || it.id == 36L) 120f else 170f
            it.id to analysis(it.id, bpm)
        }
        val match = AutomixQueueSelector.findBestNextTrack(queue[0], analyses[1L]!!, queue, 0, { analyses[it] })!!
        assertEquals(36L, match.song.id)
    }

    @Test fun widerCandidateWindowFindsStrongMatchBeyondPosition25() {
        val queue = (1L..120L).map { song(it) }
        val analyses = queue.associate {
            val bpm = if (it.id == 1L || it.id == 95L) 120f else 170f
            it.id to analysis(it.id, bpm)
        }
        val match = AutomixQueueSelector.findBestNextTrack(queue[0], analyses[1L]!!, queue, 0, { analyses[it] })!!
        assertEquals(95L, match.song.id)
    }

    @Test fun extendedArtistWindowDefersArtistPlayedFourTracksAgo() {
        fun songWithArtist(id: Long, artist: String): Song {
            val s = song(id)
            Song::class.java.getDeclaredField("artist").apply { isAccessible = true; set(s, artist) }
            Song::class.java.getDeclaredField("title").apply { isAccessible = true; set(s, "Title $id") }
            return s
        }
        val queue = listOf(
            songWithArtist(1L, "Artist A"),
            songWithArtist(2L, "Artist B"),
            songWithArtist(3L, "Artist C"),
            songWithArtist(4L, "Artist D"),
            songWithArtist(5L, "Artist E"),
            songWithArtist(6L, "Artist A"),
            songWithArtist(7L, "Artist F")
        )
        val analyses = queue.associate { it.id to analysis(it.id) }
        val match = AutomixQueueSelector.findBestNextTrack(queue[4], analyses[5L]!!, queue, 4, { analyses[it] })!!
        assertEquals(7L, match.song.id)
    }

    @Test fun compatibilityScorePrefersMatchingRhythmVocalAndDynamicsProfile() {
        val current = analysis(1, 120f).copy(
            loudnessSections = listOf(LoudnessSection(0, 300_000, -10f, 0.95f)),
            vocalSections = listOf(VocalSection(0, 300_000, 0.05f))
        )
        val matching = analysis(2, 120f).copy(
            loudnessSections = listOf(LoudnessSection(0, 300_000, -10f, 0.95f)),
            vocalSections = listOf(VocalSection(0, 300_000, 0.05f))
        )
        val mismatched = analysis(3, 120f).copy(
            beatSections = listOf(BeatSection(0, 300_000, 120f, 0.15f, emptyList())),
            loudnessSections = listOf(LoudnessSection(0, 300_000, -24f, 0.95f)),
            vocalSections = listOf(VocalSection(0, 300_000, 0.95f))
        )
        val matchScore = AutomixQueueSelector.computeCompatibilityScore(current, matching)
        val mismatchScore = AutomixQueueSelector.computeCompatibilityScore(current, mismatched)
        assertTrue("matching=$matchScore should exceed mismatched=$mismatchScore", matchScore > mismatchScore)
    }

    @Test fun lookaheadAvoidsDeadEndCandidateWhenAnotherHasStrongContinuation() {
        val queue = (1L..4L).map { song(it) }
        val analyses = mapOf(
            1L to analysis(1L, 120f),
            2L to analysis(2L, 114f), // 5% below 120, far from 126
            3L to analysis(3L, 126f), // 5% above 120, exact match with track 4
            4L to analysis(4L, 126f)
        )
        val match = AutomixQueueSelector.findBestNextTrack(queue[0], analyses[1L]!!, queue, 0, { analyses[it] })!!
        assertTrue("Expected one of the 126 BPM pair (3 or 4) over dead-end 2, got ${match.song.id}",
            match.song.id in setOf(3L, 4L))
    }

    @Test fun compatibilityScorePrefersMatchingTimbreProfile() {
        val current = analysis(1, 140f).copy(spectralCentroid = 0.62f, spectralFlatness = 0.32f)
        val similar = analysis(2, 140f).copy(spectralCentroid = 0.64f, spectralFlatness = 0.33f)
        val harsh = analysis(3, 140f).copy(spectralCentroid = 0.78f, spectralFlatness = 0.58f)
        assertTrue(AutomixQueueSelector.computeCompatibilityScore(current, similar) >
            AutomixQueueSelector.computeCompatibilityScore(current, harsh))
    }

    @Test fun localBpmIgnoresThreeHalvesAndFourThirdsHarmonicOutliers() {
        val holywatr = analysis(1, 97.9f).copy(
            mixOutMs = 151_511L,
            durationMs = 189_161L,
            beatSections = listOf(
                BeatSection(0, 24_000, 98.0f, 0.88f, emptyList()),
                BeatSection(90_797, 132_412, 97.9f, 0.87f, emptyList()),
                BeatSection(151_161, 189_160, 147.1f, 0.63f, emptyList())
            )
        )
        assertEquals(97.9f, AutomixQueueSelector.localBpm(holywatr, holywatr.mixOutMs), 0.1f)
    }

}

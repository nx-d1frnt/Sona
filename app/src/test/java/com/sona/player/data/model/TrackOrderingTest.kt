package com.sona.player.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackOrderingTest {

    private fun song(id: Long, title: String, rawTrack: Int): Song {
        val cls = Class.forName("sun.misc.Unsafe")
        val unsafe = cls.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val instance = cls.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Song::class.java) as Song
        mapOf("id" to id, "title" to title, "trackNumber" to rawTrack).forEach { (name, value) ->
            Song::class.java.getDeclaredField(name).apply {
                isAccessible = true
                set(instance, value)
            }
        }
        return instance
    }

    @Test
    fun parsesDiscAndTrackFromMediaStoreEncoding() {
        assertEquals(1, TrackOrdering.discNumber(5))
        assertEquals(5, TrackOrdering.trackInDisc(5))
        assertEquals(1, TrackOrdering.discNumber(1003))
        assertEquals(3, TrackOrdering.trackInDisc(1003))
        assertEquals(2, TrackOrdering.discNumber(2012))
        assertEquals(12, TrackOrdering.trackInDisc(2012))
    }

    @Test
    fun sortsMultiDiscAlbumsCorrectlyWithMissingTracksLast() {
        val songs = listOf(
            song(1L, "Unknown", 0),
            song(2L, "D2T2", 2002),
            song(3L, "D1T2", 1002),
            song(4L, "D2T1", 2001),
            song(5L, "D1T1", 1001)
        )
        assertTrue(TrackOrdering.hasMultipleDiscs(songs))
        assertFalse(TrackOrdering.hasMultipleDiscs(songs.filter { it.id in listOf(3L, 5L) }))
        val sorted = songs.sortedWith(TrackOrdering.ALBUM_TRACK_COMPARATOR)
        assertEquals(listOf("D1T1", "D1T2", "D2T1", "D2T2", "Unknown"), sorted.map { it.title })
    }
}

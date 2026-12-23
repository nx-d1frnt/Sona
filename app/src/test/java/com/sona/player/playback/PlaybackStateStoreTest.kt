package com.sona.player.playback

import android.net.Uri
import androidx.media3.common.Player
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.ShuffleMode
import com.sona.player.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackStateStoreTest {

    @Test
    fun resolveQueuePreservesTargetSongWhenEarlierTrackMissing() {
        val state = PersistedPlaybackState(
            queueSongIds = listOf(10L, 20L, 30L),
            currentIndex = 1,
            positionMs = 42_000L,
            shuffleMode = ShuffleMode.SMART,
            repeatMode = Player.REPEAT_MODE_ALL,
            automixMode = AutomixMode.CLASSIC_OUTRO,
            playbackSpeed = 1.25f,
            preservePitch = false
        )

        val library = listOf(
            fakeSong(20L, 180_000L),
            fakeSong(30L, 200_000L)
        )

        val resolved = state.resolveQueue(library)
        assertNotNull(resolved)
        val (queue, indexAndPos) = resolved!!
        assertEquals(listOf(20L, 30L), queue.map { it.id })
        assertEquals(0, indexAndPos.first)
        assertEquals(42_000L, indexAndPos.second)
    }

    @Test
    fun resolveQueueClampsPositionAndHandlesMissingTarget() {
        val state = PersistedPlaybackState(
            queueSongIds = listOf(1L, 2L, 3L),
            currentIndex = 1,
            positionMs = 50_000L
        )

        val library = listOf(fakeSong(1L, 100_000L))
        val resolved = state.resolveQueue(library)
        assertNotNull(resolved)
        val (queue, indexAndPos) = resolved!!
        assertEquals(listOf(1L), queue.map { it.id })
        assertEquals(0, indexAndPos.first)
        assertEquals(0L, indexAndPos.second)
    }

    @Test
    fun resolveQueueReturnsNullWhenNoSongsMatch() {
        val state = PersistedPlaybackState(queueSongIds = listOf(1L, 2L), currentIndex = 0)
        assertNull(state.resolveQueue(emptyList()))
        assertNull(state.resolveQueue(listOf(fakeSong(99L, 100_000L))))
    }

    private fun fakeSong(id: Long, durationMs: Long): Song {
        val cls = Class.forName("sun.misc.Unsafe")
        val unsafe = cls.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val song = cls.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Song::class.java) as Song
        val fields = mapOf("id" to id, "title" to "Song $id", "artist" to "Artist", "album" to "Album", "durationMs" to durationMs)
        for ((name, value) in fields) {
            Song::class.java.getDeclaredField(name).apply { isAccessible = true }.set(song, value)
        }
        return song
    }
}

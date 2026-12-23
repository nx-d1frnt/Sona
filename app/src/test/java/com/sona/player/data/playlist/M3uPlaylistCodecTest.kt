package com.sona.player.data.playlist

import com.sona.player.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uPlaylistCodecTest {

    private fun song(id: Long, title: String, artist: String, path: String, durationMs: Long = 180_000L): Song {
        val cls = Class.forName("sun.misc.Unsafe")
        val unsafe = cls.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val instance = cls.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Song::class.java) as Song
        mapOf(
            "id" to id,
            "title" to title,
            "artist" to artist,
            "album" to "Album",
            "durationMs" to durationMs,
            "filePath" to path
        ).forEach { (name, value) ->
            Song::class.java.getDeclaredField(name).apply {
                isAccessible = true
                set(instance, value)
            }
        }
        return instance
    }

    @Test
    fun exportIncludesHeaderExtinfAndPaths() {
        val songs = listOf(
            song(1L, "Midnight", "Artist A", "/storage/Music/midnight.mp3", 215_400L),
            song(2L, "Untitled", "Unknown Artist", "/storage/Music/untitled.flac", 90_000L)
        )
        val exported = M3uPlaylistCodec.export(songs)
        val lines = exported.trim().lines()
        assertEquals("#EXTM3U", lines[0])
        assertEquals("#EXTINF:215,Artist A - Midnight", lines[1])
        assertEquals("/storage/Music/midnight.mp3", lines[2])
        assertEquals("#EXTINF:90,Untitled", lines[3])
        assertEquals("/storage/Music/untitled.flac", lines[4])
    }

    @Test
    fun parseEntriesSkipsCommentsAndBomAndBlankLines() {
        val raw = "\uFEFF#EXTM3U\n\n#EXTINF:200,Track 1\n/music/a.mp3\r\n  # comment\nMusic\\b.flac\n"
        assertEquals(listOf("/music/a.mp3", "Music\\b.flac"), M3uPlaylistCodec.parseEntries(raw))
    }

    @Test
    fun matchSongsHandlesExactNormalizedAndFilenameFallback() {
        val s1 = song(1L, "One", "A", "/storage/emulated/0/Music/one.mp3")
        val s2 = song(2L, "Two", "B", "/storage/emulated/0/Music/Rock/two.flac")
        val s3 = song(3L, "Three", "C", "/storage/emulated/0/Music/Jazz/three.mp3")

        val matched = M3uPlaylistCodec.matchSongs(
            entries = listOf(
                "/storage/emulated/0/Music/one.mp3",
                "Rock\\two.flac",
                "three.mp3",
                "/storage/emulated/0/Music/one.mp3", // duplicate should be skipped
                "/missing/nope.mp3"
            ),
            librarySongs = listOf(s1, s2, s3)
        )
        assertEquals(listOf(1L, 2L, 3L), matched.map { it.id })
        assertTrue(M3uPlaylistCodec.matchSongs(emptyList(), listOf(s1)).isEmpty())
    }
}

package com.sona.player.data.playlist

import com.sona.player.data.model.Song
import java.io.File

/**
 * Pure Kotlin M3U / M3U8 playlist serializer and parser.
 */
object M3uPlaylistCodec {

    fun export(songs: List<Song>): String = buildString {
        appendLine("#EXTM3U")
        for (song in songs) {
            val seconds = (song.durationMs / 1000L).coerceAtLeast(0L)
            val display = if (song.artist.isNotBlank() && song.artist != "Unknown Artist") {
                "${song.artist} - ${song.title}"
            } else {
                song.title
            }
            appendLine("#EXTINF:$seconds,$display")
            appendLine(song.filePath.ifBlank { runCatching { song.contentUri.toString() }.getOrDefault("") })
        }
    }

    /**
     * Parses M3U/M3U8 text into entry references (file paths or URIs).
     * Comment/metadata lines (`#...`) and blank lines are skipped.
     */
    fun parseEntries(content: String): List<String> =
        content.lineSequence()
            .map { it.trim().removePrefix("\uFEFF") }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

    /**
     * Matches M3U/M3U8 entries against the user's [librarySongs].
     * Tries exact file path / content URI, normalized separators, and unique filename fallback.
     */
    fun matchSongs(entries: List<String>, librarySongs: List<Song>): List<Song> {
        if (entries.isEmpty() || librarySongs.isEmpty()) return emptyList()

        val byExactPath = HashMap<String, Song>(librarySongs.size)
        val byUri = HashMap<String, Song>(librarySongs.size)
        val byLowerName = HashMap<String, MutableList<Song>>(librarySongs.size)

        for (song in librarySongs) {
            if (song.filePath.isNotBlank()) {
                byExactPath[normalizePath(song.filePath)] = song
                val name = File(song.filePath).name.lowercase()
                if (name.isNotEmpty()) {
                    byLowerName.getOrPut(name) { mutableListOf() }.add(song)
                }
            }
            runCatching { song.contentUri.toString() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { byUri[it] = song }
        }

        val matched = mutableListOf<Song>()
        val seenIds = mutableSetOf<Long>()

        for (raw in entries) {
            val normalized = normalizePath(raw)
            val song = byUri[raw]
                ?: byExactPath[normalized]
                ?: findBySuffixOrFilename(normalized, librarySongs, byLowerName)
            if (song != null && seenIds.add(song.id)) {
                matched.add(song)
            }
        }
        return matched
    }

    private fun findBySuffixOrFilename(
        normalizedEntry: String,
        librarySongs: List<Song>,
        byLowerName: Map<String, List<Song>>
    ): Song? {
        val fileName = normalizedEntry.substringAfterLast('/').lowercase()
        if (fileName.isEmpty()) return null
        val candidates = byLowerName[fileName] ?: return null
        if (candidates.size == 1) return candidates.first()
        return candidates.firstOrNull { song ->
            val songNorm = normalizePath(song.filePath)
            songNorm.endsWith(normalizedEntry, ignoreCase = true) ||
                normalizedEntry.endsWith(songNorm, ignoreCase = true)
        }
    }

    private fun normalizePath(path: String): String =
        path.replace('\\', '/').trim()
}

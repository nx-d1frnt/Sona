package com.sona.player.data.model

/**
 * Helpers for MediaStore's multi-disc track encoding (`disc * 1000 + track`).
 */
object TrackOrdering {

    fun discNumber(rawTrackNumber: Int): Int =
        if (rawTrackNumber >= 1000) rawTrackNumber / 1000 else 1

    fun trackInDisc(rawTrackNumber: Int): Int =
        if (rawTrackNumber >= 1000) rawTrackNumber % 1000 else rawTrackNumber

    /** Comparator ordering tracks by disc number, then track number, then title. */
    val ALBUM_TRACK_COMPARATOR: Comparator<Song> = compareBy<Song>(
        { if (it.trackNumber > 0) discNumber(it.trackNumber) else Int.MAX_VALUE },
        {
            val t = trackInDisc(it.trackNumber)
            if (it.trackNumber > 0 && t > 0) t else Int.MAX_VALUE
        },
        { it.title.lowercase() }
    )

    fun hasMultipleDiscs(songs: List<Song>): Boolean =
        songs.mapNotNull { if (it.trackNumber >= 1000) discNumber(it.trackNumber) else null }
            .distinct()
            .size > 1
}

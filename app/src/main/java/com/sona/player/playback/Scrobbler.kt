package com.sona.player.playback

import android.content.Context
import android.content.Intent
import com.sona.player.data.model.Song

/**
 * Emits standard Android media metadata & playstate broadcasts understood by
 * scrobblers such as Pano Scrobbler, Last.fm, and Simple Last.fm Scrobbler.
 */
object Scrobbler {

    const val ACTION_META_CHANGED = "com.android.music.metachanged"
    const val ACTION_PLAYSTATE_CHANGED = "com.android.music.playstatechanged"

    fun notifyTrackState(
        context: Context,
        song: Song?,
        isPlaying: Boolean,
        positionMs: Long,
        metaChanged: Boolean
    ) {
        if (song == null) return
        val action = if (metaChanged) ACTION_META_CHANGED else ACTION_PLAYSTATE_CHANGED
        val intent = Intent(action).apply {
            putExtra("id", song.id)
            putExtra("artist", song.artist)
            putExtra("album", song.album)
            putExtra("track", song.title)
            putExtra("duration", song.durationMs)
            putExtra("position", positionMs.coerceAtLeast(0L))
            putExtra("playing", isPlaying)
            putExtra("scrobbling_source", context.packageName)
        }
        runCatching { context.sendBroadcast(intent) }
    }
}

package com.sona.player.playback

import android.content.Context
import androidx.media3.common.Player
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.ShuffleMode
import com.sona.player.data.model.Song
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersistedPlaybackState(
    val queueSongIds: List<Long> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val shuffleMode: ShuffleMode = ShuffleMode.OFF,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val automixMode: AutomixMode = AutomixMode.AUTO_DJ,
    val playbackSpeed: Float = 1.0f,
    val preservePitch: Boolean = true,
    val updatedAtMs: Long = 0L
) {
    fun toJsonString(): String {
        val arr = JSONArray()
        for (id in queueSongIds) arr.put(id)
        return JSONObject().apply {
            put("queueSongIds", arr)
            put("currentIndex", currentIndex)
            put("positionMs", positionMs.coerceAtLeast(0L))
            put("shuffleMode", shuffleMode.name)
            put("repeatMode", repeatMode)
            put("automixMode", automixMode.name)
            put("playbackSpeed", playbackSpeed.toDouble())
            put("preservePitch", preservePitch)
            put("updatedAtMs", updatedAtMs)
        }.toString()
    }

    /**
     * Resolves persisted song IDs against the current library, clamping the restored index
     * to the surviving queue and keeping position when the exact current song still exists.
     */
    fun resolveQueue(librarySongs: List<Song>): Pair<List<Song>, Pair<Int, Long>>? {
        if (queueSongIds.isEmpty() || librarySongs.isEmpty()) return null
        val byId = librarySongs.associateBy { it.id }
        val targetSongId = queueSongIds.getOrNull(currentIndex)
        val restored = ArrayList<Song>(queueSongIds.size)
        var restoredIndex = 0
        var matchedTarget = false
        for (id in queueSongIds) {
            val song = byId[id] ?: continue
            if (!matchedTarget && id == targetSongId) {
                restoredIndex = restored.size
                matchedTarget = true
            }
            restored.add(song)
        }
        if (restored.isEmpty()) return null
        val safeIndex = if (matchedTarget) restoredIndex else currentIndex.coerceIn(0, restored.lastIndex)
        val safePos = if (matchedTarget) {
            positionMs.coerceIn(0L, (restored[safeIndex].durationMs - 1000L).coerceAtLeast(0L))
        } else 0L
        return restored to (safeIndex to safePos)
    }

    companion object {
        fun fromJsonString(raw: String): PersistedPlaybackState? = runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("queueSongIds") ?: return null
            val ids = ArrayList<Long>(arr.length())
            for (i in 0 until arr.length()) ids.add(arr.getLong(i))
            if (ids.isEmpty()) return null
            val shuffle = runCatching { ShuffleMode.valueOf(obj.optString("shuffleMode")) }
                .getOrDefault(ShuffleMode.OFF)
            val automix = runCatching { AutomixMode.valueOf(obj.optString("automixMode")) }
                .getOrDefault(AutomixMode.AUTO_DJ)
            val repeat = obj.optInt("repeatMode", Player.REPEAT_MODE_OFF).let {
                if (it == Player.REPEAT_MODE_OFF || it == Player.REPEAT_MODE_ALL || it == Player.REPEAT_MODE_ONE) it
                else Player.REPEAT_MODE_OFF
            }
            val speed = obj.optDouble("playbackSpeed", 1.0).toFloat()
                .takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1.0f
            PersistedPlaybackState(
                queueSongIds = ids,
                currentIndex = obj.optInt("currentIndex", 0).coerceIn(0, ids.lastIndex),
                positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L),
                shuffleMode = shuffle,
                repeatMode = repeat,
                automixMode = automix,
                playbackSpeed = speed,
                preservePitch = obj.optBoolean("preservePitch", true),
                updatedAtMs = obj.optLong("updatedAtMs", 0L)
            )
        }.getOrNull()
    }
}

/**
 * Atomic JSON store for playback queue and state across process death and reboot.
 */
class PlaybackStateStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "playback_state.json")
    private val tempFile = File(context.applicationContext.filesDir, "playback_state.json.tmp")
    private val writeLock = Any()

    fun save(state: PersistedPlaybackState) {
        synchronized(writeLock) {
            runCatching {
                tempFile.writeText(state.toJsonString())
                if (!tempFile.renameTo(file)) {
                    tempFile.copyTo(file, overwrite = true)
                    tempFile.delete()
                }
            }
        }
    }

    fun load(): PersistedPlaybackState? = synchronized(writeLock) {
        if (!file.isFile) return null
        runCatching { PersistedPlaybackState.fromJsonString(file.readText()) }.getOrNull()
    }
}

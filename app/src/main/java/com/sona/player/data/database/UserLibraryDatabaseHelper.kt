package com.sona.player.data.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.sona.player.automix.AutomixTransitionTool
import com.sona.player.automix.CustomTransitionCurves
import com.sona.player.automix.CustomTransitionOverride
import com.sona.player.automix.SavedTransition
import com.sona.player.data.model.Playlist

class UserLibraryDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {
    companion object {
        private const val DATABASE_NAME = "sona_user_library.db"
        private const val DATABASE_VERSION = 7

        // Favorites table
        private const val TABLE_FAVORITES = "favorites"
        private const val COL_FAV_SONG_ID = "song_id"
        private const val COL_FAV_ADDED_AT = "added_at"

        // Playlists table
        private const val TABLE_PLAYLISTS = "playlists"
        private const val COL_PLAYLIST_ID = "id"
        private const val COL_PLAYLIST_NAME = "name"
        private const val COL_PLAYLIST_CREATED_AT = "created_at"
        private const val COL_PLAYLIST_SMART_TYPE = "smart_type"
        private const val COL_PLAYLIST_SEED_SONG_ID = "seed_song_id"
        private const val COL_PLAYLIST_AUTOMIX_MODE = "automix_mode"
        private const val COL_PLAYLIST_TRANSITION_DURATION_SEC = "transition_duration_sec"

        // Playlist tracks
        private const val TABLE_PLAYLIST_TRACKS = "playlist_tracks"
        private const val COL_PT_PLAYLIST_ID = "playlist_id"
        private const val COL_PT_SONG_ID = "song_id"
        private const val COL_PT_POSITION = "position"
        private const val COL_PT_ADDED_AT = "added_at"

        // Playlist custom transitions
        private const val TABLE_PLAYLIST_TRANSITIONS = "playlist_transitions"
        private const val COL_PTR_PLAYLIST_ID = "playlist_id"
        private const val COL_PTR_FROM_SONG_ID = "from_song_id"
        private const val COL_PTR_TO_SONG_ID = "to_song_id"
        private const val COL_PTR_TOOL = "transition_tool"
        private const val COL_PTR_DURATION_MS = "duration_ms"
        private const val COL_PTR_MIX_OUT_MS = "mix_out_ms"
        private const val COL_PTR_CUE_IN_MS = "cue_in_ms"
        private const val COL_PTR_CURVES_DATA = "curves_data"
        private const val COL_PTR_OUT_SPEED_RATIO = "out_speed_ratio"
        private const val COL_PTR_IN_SPEED_RATIO = "in_speed_ratio"
        private const val COL_PTR_PRESERVE_PITCH = "preserve_pitch"

        // Play stats table
        private const val TABLE_PLAY_STATS = "play_stats"
        private const val COL_STAT_SONG_ID = "song_id"
        private const val COL_STAT_PLAY_COUNT = "play_count"
        private const val COL_STAT_LAST_PLAYED_AT = "last_played_at"

        // Automix vibe cache table
        private const val TABLE_AUTOMIX_VIBE_CACHE = "automix_vibe_cache"
        private const val COL_AVC_VIBE_ID = "vibe_id"
        private const val COL_AVC_CACHE_KEY = "cache_key"
        private const val COL_AVC_TRACK_IDS = "track_ids"

        @Volatile
        private var instance: UserLibraryDatabaseHelper? = null

        fun getInstance(context: Context): UserLibraryDatabaseHelper {
            return instance ?: synchronized(this) {
                instance ?: UserLibraryDatabaseHelper(context).also { instance = it }
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_FAVORITES (
                $COL_FAV_SONG_ID INTEGER PRIMARY KEY,
                $COL_FAV_ADDED_AT INTEGER NOT NULL
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PLAYLISTS (
                $COL_PLAYLIST_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_PLAYLIST_NAME TEXT NOT NULL,
                $COL_PLAYLIST_CREATED_AT INTEGER NOT NULL,
                $COL_PLAYLIST_SMART_TYPE TEXT DEFAULT NULL,
                $COL_PLAYLIST_SEED_SONG_ID INTEGER DEFAULT NULL,
                $COL_PLAYLIST_AUTOMIX_MODE TEXT DEFAULT NULL,
                $COL_PLAYLIST_TRANSITION_DURATION_SEC INTEGER DEFAULT NULL
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PLAYLIST_TRANSITIONS (
                $COL_PTR_PLAYLIST_ID INTEGER NOT NULL,
                $COL_PTR_FROM_SONG_ID INTEGER NOT NULL,
                $COL_PTR_TO_SONG_ID INTEGER NOT NULL,
                $COL_PTR_TOOL TEXT DEFAULT NULL,
                $COL_PTR_DURATION_MS INTEGER DEFAULT NULL,
                $COL_PTR_MIX_OUT_MS INTEGER DEFAULT NULL,
                $COL_PTR_CUE_IN_MS INTEGER DEFAULT NULL,
                $COL_PTR_CURVES_DATA TEXT DEFAULT NULL,
                $COL_PTR_OUT_SPEED_RATIO REAL DEFAULT NULL,
                $COL_PTR_IN_SPEED_RATIO REAL DEFAULT NULL,
                $COL_PTR_PRESERVE_PITCH INTEGER DEFAULT 1,
                PRIMARY KEY ($COL_PTR_PLAYLIST_ID, $COL_PTR_FROM_SONG_ID, $COL_PTR_TO_SONG_ID),
                FOREIGN KEY ($COL_PTR_PLAYLIST_ID) REFERENCES $TABLE_PLAYLISTS($COL_PLAYLIST_ID) ON DELETE CASCADE
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PLAYLIST_TRACKS (
                $COL_PT_PLAYLIST_ID INTEGER NOT NULL,
                $COL_PT_SONG_ID INTEGER NOT NULL,
                $COL_PT_POSITION INTEGER NOT NULL,
                $COL_PT_ADDED_AT INTEGER NOT NULL,
                PRIMARY KEY ($COL_PT_PLAYLIST_ID, $COL_PT_SONG_ID),
                FOREIGN KEY ($COL_PT_PLAYLIST_ID) REFERENCES $TABLE_PLAYLISTS($COL_PLAYLIST_ID) ON DELETE CASCADE
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PLAY_STATS (
                $COL_STAT_SONG_ID INTEGER PRIMARY KEY,
                $COL_STAT_PLAY_COUNT INTEGER NOT NULL DEFAULT 0,
                $COL_STAT_LAST_PLAYED_AT INTEGER NOT NULL
            );
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_AUTOMIX_VIBE_CACHE (
                $COL_AVC_VIBE_ID TEXT PRIMARY KEY,
                $COL_AVC_CACHE_KEY TEXT NOT NULL,
                $COL_AVC_TRACK_IDS TEXT NOT NULL
            );
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE_PLAYLISTS ADD COLUMN $COL_PLAYLIST_SMART_TYPE TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE $TABLE_PLAYLISTS ADD COLUMN $COL_PLAYLIST_SEED_SONG_ID INTEGER DEFAULT NULL")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE $TABLE_PLAYLISTS ADD COLUMN $COL_PLAYLIST_AUTOMIX_MODE TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE $TABLE_PLAYLISTS ADD COLUMN $COL_PLAYLIST_TRANSITION_DURATION_SEC INTEGER DEFAULT NULL")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_PLAYLIST_TRANSITIONS (
                    $COL_PTR_PLAYLIST_ID INTEGER NOT NULL,
                    $COL_PTR_FROM_SONG_ID INTEGER NOT NULL,
                    $COL_PTR_TO_SONG_ID INTEGER NOT NULL,
                    $COL_PTR_TOOL TEXT DEFAULT NULL,
                    $COL_PTR_DURATION_MS INTEGER DEFAULT NULL,
                    $COL_PTR_MIX_OUT_MS INTEGER DEFAULT NULL,
                    $COL_PTR_CUE_IN_MS INTEGER DEFAULT NULL,
                    PRIMARY KEY ($COL_PTR_PLAYLIST_ID, $COL_PTR_FROM_SONG_ID, $COL_PTR_TO_SONG_ID),
                    FOREIGN KEY ($COL_PTR_PLAYLIST_ID) REFERENCES $TABLE_PLAYLISTS($COL_PLAYLIST_ID) ON DELETE CASCADE
                );
                """.trimIndent()
            )
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE $TABLE_PLAYLIST_TRANSITIONS ADD COLUMN $COL_PTR_CURVES_DATA TEXT DEFAULT NULL")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE $TABLE_PLAYLIST_TRANSITIONS ADD COLUMN $COL_PTR_OUT_SPEED_RATIO REAL DEFAULT NULL")
            db.execSQL("ALTER TABLE $TABLE_PLAYLIST_TRANSITIONS ADD COLUMN $COL_PTR_IN_SPEED_RATIO REAL DEFAULT NULL")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE $TABLE_PLAYLIST_TRANSITIONS ADD COLUMN $COL_PTR_PRESERVE_PITCH INTEGER DEFAULT 1")
        }
        if (oldVersion < 7) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_AUTOMIX_VIBE_CACHE (
                    $COL_AVC_VIBE_ID TEXT PRIMARY KEY,
                    $COL_AVC_CACHE_KEY TEXT NOT NULL,
                    $COL_AVC_TRACK_IDS TEXT NOT NULL
                );
                """.trimIndent()
            )
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    // --- Favorites ---

    fun getFavoriteSongIds(): Set<Long> {
        val result = mutableSetOf<Long>()
        val db = readableDatabase
        db.query(
            TABLE_FAVORITES,
            arrayOf(COL_FAV_SONG_ID),
            null,
            null,
            null,
            null,
            "$COL_FAV_ADDED_AT DESC"
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(COL_FAV_SONG_ID)
            while (cursor.moveToNext()) {
                result.add(cursor.getLong(idCol))
            }
        }
        return result
    }

    fun isFavorite(songId: Long): Boolean {
        val db = readableDatabase
        db.query(
            TABLE_FAVORITES,
            arrayOf(COL_FAV_SONG_ID),
            "$COL_FAV_SONG_ID = ?",
            arrayOf(songId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    fun setFavorite(songId: Long, isFavorite: Boolean) {
        val db = writableDatabase
        if (isFavorite) {
            val values = ContentValues().apply {
                put(COL_FAV_SONG_ID, songId)
                put(COL_FAV_ADDED_AT, System.currentTimeMillis())
            }
            db.insertWithOnConflict(TABLE_FAVORITES, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            db.delete(TABLE_FAVORITES, "$COL_FAV_SONG_ID = ?", arrayOf(songId.toString()))
        }
    }

    // --- Playlists ---

    fun getAllPlaylists(): List<Playlist> {
        val playlists = mutableListOf<Playlist>()
        val db = readableDatabase
        val query = """
            SELECT p.$COL_PLAYLIST_ID, p.$COL_PLAYLIST_NAME, p.$COL_PLAYLIST_CREATED_AT,
                   p.$COL_PLAYLIST_SMART_TYPE, p.$COL_PLAYLIST_SEED_SONG_ID,
                   p.$COL_PLAYLIST_AUTOMIX_MODE, p.$COL_PLAYLIST_TRANSITION_DURATION_SEC,
                   COUNT(pt.$COL_PT_SONG_ID) AS track_count
            FROM $TABLE_PLAYLISTS p
            LEFT JOIN $TABLE_PLAYLIST_TRACKS pt ON p.$COL_PLAYLIST_ID = pt.$COL_PT_PLAYLIST_ID
            GROUP BY p.$COL_PLAYLIST_ID
            ORDER BY p.$COL_PLAYLIST_NAME COLLATE NOCASE ASC
        """.trimIndent()

        db.rawQuery(query, null).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(COL_PLAYLIST_ID)
            val nameCol = cursor.getColumnIndexOrThrow(COL_PLAYLIST_NAME)
            val createdCol = cursor.getColumnIndexOrThrow(COL_PLAYLIST_CREATED_AT)
            val smartTypeCol = cursor.getColumnIndexOrThrow(COL_PLAYLIST_SMART_TYPE)
            val seedSongIdCol = cursor.getColumnIndexOrThrow(COL_PLAYLIST_SEED_SONG_ID)
            val automixModeCol = cursor.getColumnIndexOrThrow(COL_PLAYLIST_AUTOMIX_MODE)
            val transitionDurationCol = cursor.getColumnIndexOrThrow(COL_PLAYLIST_TRANSITION_DURATION_SEC)
            val countCol = cursor.getColumnIndexOrThrow("track_count")

            while (cursor.moveToNext()) {
                val seedSongId = if (!cursor.isNull(seedSongIdCol)) cursor.getLong(seedSongIdCol) else null
                val transitionDurationSec = if (!cursor.isNull(transitionDurationCol)) cursor.getInt(transitionDurationCol) else null
                playlists.add(
                    Playlist(
                        id = cursor.getLong(idCol),
                        name = cursor.getString(nameCol),
                        trackCount = cursor.getInt(countCol),
                        createdAt = cursor.getLong(createdCol),
                        smartType = cursor.getString(smartTypeCol),
                        seedSongId = seedSongId,
                        automixMode = cursor.getString(automixModeCol),
                        transitionDurationSec = transitionDurationSec
                    )
                )
            }
        }
        return playlists
    }

    fun createPlaylist(name: String): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_PLAYLIST_NAME, name.trim())
            put(COL_PLAYLIST_CREATED_AT, System.currentTimeMillis())
        }
        return db.insert(TABLE_PLAYLISTS, null, values)
    }

    fun createSmartPlaylist(name: String, smartType: String, seedSongId: Long? = null): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_PLAYLIST_NAME, name.trim())
            put(COL_PLAYLIST_CREATED_AT, System.currentTimeMillis())
            put(COL_PLAYLIST_SMART_TYPE, smartType)
            if (seedSongId != null) {
                put(COL_PLAYLIST_SEED_SONG_ID, seedSongId)
            } else {
                putNull(COL_PLAYLIST_SEED_SONG_ID)
            }
        }
        return db.insert(TABLE_PLAYLISTS, null, values)
    }

    fun replacePlaylistTracks(playlistId: Long, songIds: List<Long>): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_PLAYLIST_TRACKS, "$COL_PT_PLAYLIST_ID = ?", arrayOf(playlistId.toString()))
            val now = System.currentTimeMillis()
            songIds.forEachIndexed { index, songId ->
                val values = ContentValues().apply {
                    put(COL_PT_PLAYLIST_ID, playlistId)
                    put(COL_PT_SONG_ID, songId)
                    put(COL_PT_POSITION, index)
                    put(COL_PT_ADDED_AT, now)
                }
                db.insertWithOnConflict(TABLE_PLAYLIST_TRACKS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
            return true
        } catch (_: Exception) {
            return false
        } finally {
            db.endTransaction()
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String): Boolean {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_PLAYLIST_NAME, newName.trim())
        }
        return db.update(TABLE_PLAYLISTS, values, "$COL_PLAYLIST_ID = ?", arrayOf(playlistId.toString())) > 0
    }

    fun deletePlaylist(playlistId: Long): Boolean {
        val db = writableDatabase
        return db.delete(TABLE_PLAYLISTS, "$COL_PLAYLIST_ID = ?", arrayOf(playlistId.toString())) > 0
    }

    fun getPlaylistTrackIds(playlistId: Long): List<Long> {
        val trackIds = mutableListOf<Long>()
        val db = readableDatabase
        db.query(
            TABLE_PLAYLIST_TRACKS,
            arrayOf(COL_PT_SONG_ID),
            "$COL_PT_PLAYLIST_ID = ?",
            arrayOf(playlistId.toString()),
            null,
            null,
            "$COL_PT_POSITION ASC"
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(COL_PT_SONG_ID)
            while (cursor.moveToNext()) {
                trackIds.add(cursor.getLong(idCol))
            }
        }
        return trackIds
    }

    fun addTrackToPlaylist(playlistId: Long, songId: Long): Boolean {
        val db = writableDatabase
        // Find max position
        var nextPos = 0
        db.query(
            TABLE_PLAYLIST_TRACKS,
            arrayOf("MAX($COL_PT_POSITION)"),
            "$COL_PT_PLAYLIST_ID = ?",
            arrayOf(playlistId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                nextPos = cursor.getInt(0) + 1
            }
        }

        val values = ContentValues().apply {
            put(COL_PT_PLAYLIST_ID, playlistId)
            put(COL_PT_SONG_ID, songId)
            put(COL_PT_POSITION, nextPos)
            put(COL_PT_ADDED_AT, System.currentTimeMillis())
        }
        return db.insertWithOnConflict(
            TABLE_PLAYLIST_TRACKS,
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        ) != -1L
    }

    fun removeTrackFromPlaylist(playlistId: Long, songId: Long): Boolean {
        val db = writableDatabase
        return db.delete(
            TABLE_PLAYLIST_TRACKS,
            "$COL_PT_PLAYLIST_ID = ? AND $COL_PT_SONG_ID = ?",
            arrayOf(playlistId.toString(), songId.toString())
        ) > 0
    }

    fun updatePlaylistAutomixSettings(
        playlistId: Long,
        automixMode: String?,
        transitionDurationSec: Int?
    ): Boolean {
        val db = writableDatabase
        val values = ContentValues().apply {
            if (automixMode != null) put(COL_PLAYLIST_AUTOMIX_MODE, automixMode) else putNull(COL_PLAYLIST_AUTOMIX_MODE)
            if (transitionDurationSec != null) put(COL_PLAYLIST_TRANSITION_DURATION_SEC, transitionDurationSec) else putNull(COL_PLAYLIST_TRANSITION_DURATION_SEC)
        }
        return db.update(TABLE_PLAYLISTS, values, "$COL_PLAYLIST_ID = ?", arrayOf(playlistId.toString())) > 0
    }

    fun getPlaylistTransitions(playlistId: Long): Map<String, CustomTransitionOverride> {
        val result = mutableMapOf<String, CustomTransitionOverride>()
        val db = readableDatabase
        db.query(
            TABLE_PLAYLIST_TRANSITIONS,
            arrayOf(
                COL_PTR_FROM_SONG_ID, COL_PTR_TO_SONG_ID, COL_PTR_TOOL,
                COL_PTR_DURATION_MS, COL_PTR_MIX_OUT_MS, COL_PTR_CUE_IN_MS,
                COL_PTR_CURVES_DATA, COL_PTR_OUT_SPEED_RATIO, COL_PTR_IN_SPEED_RATIO,
                COL_PTR_PRESERVE_PITCH
            ),
            "$COL_PTR_PLAYLIST_ID = ?",
            arrayOf(playlistId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            val fromCol = cursor.getColumnIndexOrThrow(COL_PTR_FROM_SONG_ID)
            val toCol = cursor.getColumnIndexOrThrow(COL_PTR_TO_SONG_ID)
            val toolCol = cursor.getColumnIndexOrThrow(COL_PTR_TOOL)
            val durCol = cursor.getColumnIndexOrThrow(COL_PTR_DURATION_MS)
            val outCol = cursor.getColumnIndexOrThrow(COL_PTR_MIX_OUT_MS)
            val cueCol = cursor.getColumnIndexOrThrow(COL_PTR_CUE_IN_MS)
            val curvesCol = cursor.getColumnIndexOrThrow(COL_PTR_CURVES_DATA)
            val outSpeedCol = cursor.getColumnIndexOrThrow(COL_PTR_OUT_SPEED_RATIO)
            val inSpeedCol = cursor.getColumnIndexOrThrow(COL_PTR_IN_SPEED_RATIO)
            val pitchCol = cursor.getColumnIndexOrThrow(COL_PTR_PRESERVE_PITCH)
            while (cursor.moveToNext()) {
                val fromId = cursor.getLong(fromCol)
                val toId = cursor.getLong(toCol)
                val tool = if (!cursor.isNull(toolCol)) {
                    runCatching { AutomixTransitionTool.valueOf(cursor.getString(toolCol)) }.getOrNull()
                } else null
                val durationMs = if (!cursor.isNull(durCol)) cursor.getLong(durCol) else null
                val mixOutMs = if (!cursor.isNull(outCol)) cursor.getLong(outCol) else null
                val cueInMs = if (!cursor.isNull(cueCol)) cursor.getLong(cueCol) else null
                val curves = if (!cursor.isNull(curvesCol)) CustomTransitionCurves.deserialize(cursor.getString(curvesCol)) else null
                val outSpeed = if (!cursor.isNull(outSpeedCol)) cursor.getFloat(outSpeedCol) else null
                val inSpeed = if (!cursor.isNull(inSpeedCol)) cursor.getFloat(inSpeedCol) else null
                val preservePitch = if (cursor.isNull(pitchCol)) true else cursor.getInt(pitchCol) != 0
                val override = CustomTransitionOverride(fromId, toId, tool, durationMs, mixOutMs, cueInMs, curves, outSpeed, inSpeed, preservePitch)
                if (!override.isEmpty) {
                    result[SavedTransition.key(fromId, toId)] = override
                }
            }
        }
        return result
    }

    fun setPlaylistTransition(playlistId: Long, override: CustomTransitionOverride): Boolean {
        if (override.isEmpty) {
            return clearPlaylistTransition(playlistId, override.fromSongId, override.toSongId)
        }
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COL_PTR_PLAYLIST_ID, playlistId)
            put(COL_PTR_FROM_SONG_ID, override.fromSongId)
            put(COL_PTR_TO_SONG_ID, override.toSongId)
            if (override.tool != null) put(COL_PTR_TOOL, override.tool.name) else putNull(COL_PTR_TOOL)
            if (override.durationMs != null) put(COL_PTR_DURATION_MS, override.durationMs) else putNull(COL_PTR_DURATION_MS)
            if (override.mixOutMs != null) put(COL_PTR_MIX_OUT_MS, override.mixOutMs) else putNull(COL_PTR_MIX_OUT_MS)
            if (override.cueInMs != null) put(COL_PTR_CUE_IN_MS, override.cueInMs) else putNull(COL_PTR_CUE_IN_MS)
            val serializedCurves = override.curves?.serialize()
            if (serializedCurves != null) put(COL_PTR_CURVES_DATA, serializedCurves) else putNull(COL_PTR_CURVES_DATA)
            if (override.outgoingSpeedRatio != null) put(COL_PTR_OUT_SPEED_RATIO, override.outgoingSpeedRatio) else putNull(COL_PTR_OUT_SPEED_RATIO)
            if (override.incomingSpeedRatio != null) put(COL_PTR_IN_SPEED_RATIO, override.incomingSpeedRatio) else putNull(COL_PTR_IN_SPEED_RATIO)
            put(COL_PTR_PRESERVE_PITCH, if (override.preservePitch) 1 else 0)
        }
        return db.insertWithOnConflict(TABLE_PLAYLIST_TRANSITIONS, null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L
    }

    fun clearPlaylistTransition(playlistId: Long, fromSongId: Long, toSongId: Long): Boolean {
        val db = writableDatabase
        return db.delete(
            TABLE_PLAYLIST_TRANSITIONS,
            "$COL_PTR_PLAYLIST_ID = ? AND $COL_PTR_FROM_SONG_ID = ? AND $COL_PTR_TO_SONG_ID = ?",
            arrayOf(playlistId.toString(), fromSongId.toString(), toSongId.toString())
        ) > 0
    }

    // --- Play Stats (Play count & Recently played) ---

    fun recordPlay(songId: Long) {
        val db = writableDatabase
        val query = """
            INSERT INTO $TABLE_PLAY_STATS ($COL_STAT_SONG_ID, $COL_STAT_PLAY_COUNT, $COL_STAT_LAST_PLAYED_AT)
            VALUES (?, 1, ?)
            ON CONFLICT($COL_STAT_SONG_ID) DO UPDATE SET
                $COL_STAT_PLAY_COUNT = $COL_STAT_PLAY_COUNT + 1,
                $COL_STAT_LAST_PLAYED_AT = ?
        """.trimIndent()
        val now = System.currentTimeMillis()
        db.execSQL(query, arrayOf(songId, now, now))
    }

    fun getTopPlayedSongIds(limit: Int = 50): List<Long> {
        val result = mutableListOf<Long>()
        val db = readableDatabase
        db.query(
            TABLE_PLAY_STATS,
            arrayOf(COL_STAT_SONG_ID),
            "$COL_STAT_PLAY_COUNT > 0",
            null,
            null,
            null,
            "$COL_STAT_PLAY_COUNT DESC, $COL_STAT_LAST_PLAYED_AT DESC",
            limit.toString()
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(COL_STAT_SONG_ID)
            while (cursor.moveToNext()) {
                result.add(cursor.getLong(idCol))
            }
        }
        return result
    }

    /** Bounded history snapshot for shuffle cooldowns; uses existing timestamps. */
    fun getRecentlyPlayedSongIds(sinceMs: Long, limit: Int = 200): Set<Long> {
        val result = mutableSetOf<Long>()
        readableDatabase.query(TABLE_PLAY_STATS, arrayOf(COL_STAT_SONG_ID),
            "$COL_STAT_LAST_PLAYED_AT >= ?", arrayOf(sinceMs.toString()), null, null,
            "$COL_STAT_LAST_PLAYED_AT DESC", limit.coerceIn(1, 1000).toString()).use { cursor ->
            while (cursor.moveToNext()) result += cursor.getLong(0)
        }
        return result
    }

    /** Returns song IDs ordered most-recently-played first (with play_count > 0). */
    fun getRecentlyPlayedOrderedSongIds(limit: Int = 100): List<Long> {
        val result = mutableListOf<Long>()
        readableDatabase.query(
            TABLE_PLAY_STATS,
            arrayOf(COL_STAT_SONG_ID),
            "$COL_STAT_PLAY_COUNT > 0",
            null,
            null,
            null,
            "$COL_STAT_LAST_PLAYED_AT DESC",
            limit.coerceIn(1, 500).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) result += cursor.getLong(0)
        }
        return result
    }

    fun getPlayStats(): Map<Long, Int> {
        val result = mutableMapOf<Long, Int>()
        val db = readableDatabase
        db.query(
            TABLE_PLAY_STATS,
            arrayOf(COL_STAT_SONG_ID, COL_STAT_PLAY_COUNT),
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(COL_STAT_SONG_ID)
            val countCol = cursor.getColumnIndexOrThrow(COL_STAT_PLAY_COUNT)
            while (cursor.moveToNext()) {
                result[cursor.getLong(idCol)] = cursor.getInt(countCol)
            }
        }
        return result
    }

    // --- Automix vibe cache ---

    fun getAutomixVibeCache(): Map<String, Pair<String, List<Long>>> {
        val result = mutableMapOf<String, Pair<String, List<Long>>>()
        readableDatabase.query(
            TABLE_AUTOMIX_VIBE_CACHE,
            arrayOf(COL_AVC_VIBE_ID, COL_AVC_CACHE_KEY, COL_AVC_TRACK_IDS),
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            val vibeCol = cursor.getColumnIndexOrThrow(COL_AVC_VIBE_ID)
            val keyCol = cursor.getColumnIndexOrThrow(COL_AVC_CACHE_KEY)
            val idsCol = cursor.getColumnIndexOrThrow(COL_AVC_TRACK_IDS)
            while (cursor.moveToNext()) {
                val vibeId = cursor.getString(vibeCol)
                val cacheKey = cursor.getString(keyCol)
                val rawIds = cursor.getString(idsCol)
                val ids = if (rawIds.isBlank()) {
                    emptyList()
                } else {
                    rawIds.split(',').mapNotNull { it.trim().toLongOrNull() }
                }
                result[vibeId] = cacheKey to ids
            }
        }
        return result
    }

    fun saveAutomixVibeCache(vibeId: String, cacheKey: String, trackIds: List<Long>) {
        val values = ContentValues().apply {
            put(COL_AVC_VIBE_ID, vibeId)
            put(COL_AVC_CACHE_KEY, cacheKey)
            put(COL_AVC_TRACK_IDS, trackIds.joinToString(","))
        }
        writableDatabase.insertWithOnConflict(
            TABLE_AUTOMIX_VIBE_CACHE,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }
}

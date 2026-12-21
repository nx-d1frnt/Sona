package com.sona.player.automix

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * High-performance, crash-resilient local SQLite storage for Automix track analysis.
 * Replaces O(N^2) monolithic JSON rewrites with O(1) single-row transactions.
 */
class AnalysisDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {
    companion object {
        private const val DATABASE_NAME = "sona_automix_analysis.db"
        private const val DATABASE_VERSION = 10

        private const val TABLE_NAME = "track_analysis"
        private const val COL_SONG_ID = "song_id"
        private const val COL_BPM = "bpm"
        private const val COL_ENERGY = "energy"
        private const val COL_ENERGY_VERSION = "energy_version"
        private const val COL_CUE_IN_MS = "cue_in_ms"
        private const val COL_MIX_OUT_MS = "mix_out_ms"
        private const val COL_MID_MIX_OUT_MS = "mid_mix_out_ms"
        private const val COL_MID_MIX_CONFIDENCE = "mid_mix_confidence"
        private const val COL_DEEP_CUE_IN_MS = "deep_cue_in_ms"
        private const val COL_CROSSFADE_DURATION_MS = "crossfade_duration_ms"
        private const val COL_DURATION_MS = "duration_ms"
        private const val COL_FEATURE_ANALYSIS_ATTEMPTED = "feature_analysis_attempted"
        private const val COL_LOUDNESS_ANALYZED = "loudness_analyzed"
        private const val COL_BEATS_JSON = "beats_json"
        private const val COL_VOCALS_JSON = "vocals_json"
        private const val COL_VOCALS_BLOB = "vocals_blob"
        private const val COL_VOCAL_VERSION = "vocal_version"
        private const val COL_LOUDNESS_JSON = "loudness_json"
        private const val COL_KEY_INDEX = "key_index"
        private const val COL_KEY_CONFIDENCE = "key_confidence"
        private const val COL_KEY_ANALYZED = "key_analyzed"
        private const val COL_INTRO_KEY_INDEX = "intro_key_index"
        private const val COL_INTRO_KEY_CONFIDENCE = "intro_key_confidence"
        private const val COL_OUTRO_KEY_INDEX = "outro_key_index"
        private const val COL_OUTRO_KEY_CONFIDENCE = "outro_key_confidence"
        private const val COL_SPECTRAL_CENTROID = "spectral_centroid"
        private const val COL_SPECTRAL_FLATNESS = "spectral_flatness"
        private const val COL_TIMBRE_ANALYZED = "timbre_analyzed"
        private const val COL_ANALYSIS_FAILED = "analysis_failed"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_NAME (
                $COL_SONG_ID INTEGER PRIMARY KEY,
                $COL_BPM REAL NOT NULL,
                $COL_ENERGY REAL NOT NULL,
                $COL_ENERGY_VERSION INTEGER NOT NULL DEFAULT 0,
                $COL_CUE_IN_MS INTEGER NOT NULL,
                $COL_MIX_OUT_MS INTEGER NOT NULL,
                $COL_MID_MIX_OUT_MS INTEGER NOT NULL,
                $COL_MID_MIX_CONFIDENCE REAL NOT NULL,
                $COL_DEEP_CUE_IN_MS INTEGER NOT NULL,
                $COL_CROSSFADE_DURATION_MS INTEGER NOT NULL,
                $COL_DURATION_MS INTEGER NOT NULL,
                $COL_FEATURE_ANALYSIS_ATTEMPTED INTEGER NOT NULL,
                $COL_LOUDNESS_ANALYZED INTEGER NOT NULL,
                $COL_BEATS_JSON TEXT,
                $COL_VOCALS_JSON TEXT,
                $COL_VOCALS_BLOB BLOB,
                $COL_VOCAL_VERSION INTEGER NOT NULL DEFAULT 0,
                $COL_LOUDNESS_JSON TEXT,
                $COL_KEY_INDEX INTEGER NOT NULL DEFAULT -1,
                $COL_KEY_CONFIDENCE REAL NOT NULL DEFAULT 0,
                $COL_KEY_ANALYZED INTEGER NOT NULL DEFAULT 0,
                $COL_INTRO_KEY_INDEX INTEGER NOT NULL DEFAULT -1,
                $COL_INTRO_KEY_CONFIDENCE REAL NOT NULL DEFAULT 0,
                $COL_OUTRO_KEY_INDEX INTEGER NOT NULL DEFAULT -1,
                $COL_OUTRO_KEY_CONFIDENCE REAL NOT NULL DEFAULT 0,
                $COL_SPECTRAL_CENTROID REAL NOT NULL DEFAULT -1,
                $COL_SPECTRAL_FLATNESS REAL NOT NULL DEFAULT -1,
                $COL_TIMBRE_ANALYZED INTEGER NOT NULL DEFAULT 0,
                $COL_ANALYSIS_FAILED INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v2: musical key. Existing rows get key_analyzed = 0 and are enriched lazily.
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_KEY_INDEX INTEGER NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_KEY_CONFIDENCE REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_KEY_ANALYZED INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            // Preserve other analysis while scheduling old YAMNet-only vocal data for enrichment.
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_VOCAL_VERSION INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            // v4: improved key detection (spectral peak-picking and modern Temperley profiles).
            // Re-analyze key for existing rows on their next enrichment pass.
            db.execSQL("UPDATE $TABLE_NAME SET $COL_KEY_ANALYZED = 0, $COL_KEY_INDEX = -1, $COL_KEY_CONFIDENCE = 0")
        }
        if (oldVersion < 5) {
            // Recompute energy lazily while preserving beats, cues, key and vocals.
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_ENERGY_VERSION INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 6) {
            // v6: bassline-inclusive FFT key detection and margin-aware confidence.
            db.execSQL("UPDATE $TABLE_NAME SET $COL_KEY_ANALYZED = 0, $COL_KEY_INDEX = -1, $COL_KEY_CONFIDENCE = 0")
        }
        if (oldVersion < 7) {
            // v7: compact binary vocal section storage + failed-track marker.
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_VOCALS_BLOB BLOB")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_ANALYSIS_FAILED INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 8) {
            // v8: linear-magnitude spectral prominence key detection.
            db.execSQL("UPDATE $TABLE_NAME SET $COL_KEY_ANALYZED = 0, $COL_KEY_INDEX = -1, $COL_KEY_CONFIDENCE = 0")
        }
        if (oldVersion < 9) {
            // v9: optional local intro/outro keys; existing tracks keep working via whole-track fallback.
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_INTRO_KEY_INDEX INTEGER NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_INTRO_KEY_CONFIDENCE REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_OUTRO_KEY_INDEX INTEGER NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_OUTRO_KEY_CONFIDENCE REAL NOT NULL DEFAULT 0")
        }
        if (oldVersion < 10) {
            // v10: spectral centroid & flatness for timbre similarity; lazily enriched on old rows.
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_SPECTRAL_CENTROID REAL NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_SPECTRAL_FLATNESS REAL NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COL_TIMBRE_ANALYZED INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun insertOrUpdate(analysis: TrackAnalysis) {
        val db = writableDatabase
        val values = analysisToContentValues(analysis)
        db.insertWithOnConflict(TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun insertAll(analyses: Collection<TrackAnalysis>) {
        if (analyses.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (analysis in analyses) {
                val values = analysisToContentValues(analysis)
                db.insertWithOnConflict(TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getAll(): Map<Long, TrackAnalysis> {
        val result = mutableMapOf<Long, TrackAnalysis>()
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT * FROM $TABLE_NAME", null)
        cursor.use {
            val songIdCol = it.getColumnIndexOrThrow(COL_SONG_ID)
            val bpmCol = it.getColumnIndexOrThrow(COL_BPM)
            val energyCol = it.getColumnIndexOrThrow(COL_ENERGY)
            val energyVersionCol = it.getColumnIndexOrThrow(COL_ENERGY_VERSION)
            val cueInCol = it.getColumnIndexOrThrow(COL_CUE_IN_MS)
            val mixOutCol = it.getColumnIndexOrThrow(COL_MIX_OUT_MS)
            val midMixOutCol = it.getColumnIndexOrThrow(COL_MID_MIX_OUT_MS)
            val midConfCol = it.getColumnIndexOrThrow(COL_MID_MIX_CONFIDENCE)
            val deepCueCol = it.getColumnIndexOrThrow(COL_DEEP_CUE_IN_MS)
            val crossfadeCol = it.getColumnIndexOrThrow(COL_CROSSFADE_DURATION_MS)
            val durationCol = it.getColumnIndexOrThrow(COL_DURATION_MS)
            val featAttemptedCol = it.getColumnIndexOrThrow(COL_FEATURE_ANALYSIS_ATTEMPTED)
            val loudnessAnalyzedCol = it.getColumnIndexOrThrow(COL_LOUDNESS_ANALYZED)
            val beatsJsonCol = it.getColumnIndexOrThrow(COL_BEATS_JSON)
            val vocalsJsonCol = it.getColumnIndexOrThrow(COL_VOCALS_JSON)
            val vocalsBlobCol = it.getColumnIndexOrThrow(COL_VOCALS_BLOB)
            val vocalVersionCol = it.getColumnIndexOrThrow(COL_VOCAL_VERSION)
            val loudnessJsonCol = it.getColumnIndexOrThrow(COL_LOUDNESS_JSON)
            val keyIndexCol = it.getColumnIndexOrThrow(COL_KEY_INDEX)
            val keyConfidenceCol = it.getColumnIndexOrThrow(COL_KEY_CONFIDENCE)
            val keyAnalyzedCol = it.getColumnIndexOrThrow(COL_KEY_ANALYZED)
            val introKeyIndexCol = it.getColumnIndexOrThrow(COL_INTRO_KEY_INDEX)
            val introKeyConfidenceCol = it.getColumnIndexOrThrow(COL_INTRO_KEY_CONFIDENCE)
            val outroKeyIndexCol = it.getColumnIndexOrThrow(COL_OUTRO_KEY_INDEX)
            val outroKeyConfidenceCol = it.getColumnIndexOrThrow(COL_OUTRO_KEY_CONFIDENCE)
            val spectralCentroidCol = it.getColumnIndexOrThrow(COL_SPECTRAL_CENTROID)
            val spectralFlatnessCol = it.getColumnIndexOrThrow(COL_SPECTRAL_FLATNESS)
            val timbreAnalyzedCol = it.getColumnIndexOrThrow(COL_TIMBRE_ANALYZED)
            val analysisFailedCol = it.getColumnIndexOrThrow(COL_ANALYSIS_FAILED)

            while (it.moveToNext()) {
                val songId = it.getLong(songIdCol)
                val dur = it.getLong(durationCol).coerceAtLeast(15_000L)
                val rawMid = it.getLong(midMixOutCol)
                val safeMid = rawMid.coerceIn((dur * 0.50f).toLong(), (dur * 0.67f).toLong())
                val vocalsBlob = if (!it.isNull(vocalsBlobCol)) it.getBlob(vocalsBlobCol) else null
                val vocals = if (vocalsBlob != null) decodeVocalsBlob(vocalsBlob) else parseVocalsJson(it.getString(vocalsJsonCol))
                val analysis = TrackAnalysis(
                    songId = songId,
                    bpm = it.getFloat(bpmCol),
                    energy = it.getFloat(energyCol),
                    energyAnalysisVersion = it.getInt(energyVersionCol),
                    cueInMs = it.getLong(cueInCol),
                    mixOutMs = it.getLong(mixOutCol),
                    midMixOutMs = safeMid,
                    midMixConfidence = it.getFloat(midConfCol).coerceIn(0f, 1f),
                    deepCueInMs = it.getLong(deepCueCol),
                    crossfadeDurationMs = it.getLong(crossfadeCol),
                    durationMs = dur,
                    beatSections = parseBeatsJson(it.getString(beatsJsonCol)),
                    vocalSections = vocals,
                    vocalAnalysisVersion = it.getInt(vocalVersionCol),
                    loudnessSections = parseLoudnessJson(it.getString(loudnessJsonCol)),
                    featureAnalysisAttempted = it.getInt(featAttemptedCol) == 1,
                    loudnessAnalyzed = it.getInt(loudnessAnalyzedCol) == 1,
                    keyIndex = it.getInt(keyIndexCol).takeIf { k -> k in 0..23 } ?: -1,
                    keyConfidence = it.getFloat(keyConfidenceCol).takeIf { c -> c.isFinite() }?.coerceIn(0f, 1f) ?: 0f,
                    keyAnalyzed = it.getInt(keyAnalyzedCol) == 1,
                    introKeyIndex = it.getInt(introKeyIndexCol).takeIf { k -> k in 0..23 } ?: -1,
                    introKeyConfidence = it.getFloat(introKeyConfidenceCol).takeIf { c -> c.isFinite() }?.coerceIn(0f, 1f) ?: 0f,
                    outroKeyIndex = it.getInt(outroKeyIndexCol).takeIf { k -> k in 0..23 } ?: -1,
                    outroKeyConfidence = it.getFloat(outroKeyConfidenceCol).takeIf { c -> c.isFinite() }?.coerceIn(0f, 1f) ?: 0f,
                    spectralCentroid = it.getFloat(spectralCentroidCol).takeIf { v -> v.isFinite() && v in 0f..1f } ?: -1f,
                    spectralFlatness = it.getFloat(spectralFlatnessCol).takeIf { v -> v.isFinite() && v in 0f..1f } ?: -1f,
                    timbreAnalyzed = it.getInt(timbreAnalyzedCol) == 1,
                    analysisFailed = it.getInt(analysisFailedCol) == 1
                )
                result[songId] = analysis
            }
        }
        return result
    }

    fun count(): Int {
        val db = readableDatabase
        val cursor = db.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null)
        return cursor.use {
            if (it.moveToNext()) it.getInt(0) else 0
        }
    }

    fun clearAll(): Int {
        return writableDatabase.delete(TABLE_NAME, null, null)
    }

    private fun analysisToContentValues(analysis: TrackAnalysis): ContentValues {
        val safeBpm = if (analysis.bpm.isFinite()) analysis.bpm else 120.0f
        val safeEnergy = if (analysis.energy.isFinite()) analysis.energy else 0.6f
        val beatsJson = JSONArray().apply {
            analysis.beatSections.forEach { section ->
                put(JSONObject().apply {
                    put("start", section.startMs)
                    put("end", section.endMs)
                    put("bpm", section.bpm)
                    put("confidence", section.confidence)
                    put("downbeatPhase", section.downbeatPhase)
                    put("downbeatConfidence", section.downbeatConfidence)
                    put("times", JSONArray(section.beatsMs))
                })
            }
        }.toString()

        val vocalsBlob = encodeVocalsBlob(analysis.vocalSections)

        val loudnessJson = JSONArray().apply {
            analysis.loudnessSections.forEach { section ->
                put(JSONObject().apply {
                    put("start", section.startMs)
                    put("end", section.endMs)
                    put("lufs", section.lufs)
                    put("peak", section.samplePeak)
                })
            }
        }.toString()

        return ContentValues().apply {
            put(COL_SONG_ID, analysis.songId)
            put(COL_BPM, safeBpm)
            put(COL_ENERGY, safeEnergy)
            put(COL_ENERGY_VERSION, analysis.energyAnalysisVersion)
            put(COL_CUE_IN_MS, analysis.cueInMs)
            put(COL_MIX_OUT_MS, analysis.mixOutMs)
            put(COL_MID_MIX_OUT_MS, analysis.midMixOutMs)
            put(COL_MID_MIX_CONFIDENCE, analysis.midMixConfidence)
            put(COL_DEEP_CUE_IN_MS, analysis.deepCueInMs)
            put(COL_CROSSFADE_DURATION_MS, analysis.crossfadeDurationMs)
            put(COL_DURATION_MS, analysis.durationMs)
            put(COL_FEATURE_ANALYSIS_ATTEMPTED, if (analysis.featureAnalysisAttempted) 1 else 0)
            put(COL_LOUDNESS_ANALYZED, if (analysis.loudnessAnalyzed) 1 else 0)
            put(COL_BEATS_JSON, beatsJson)
            putNull(COL_VOCALS_JSON)
            put(COL_VOCALS_BLOB, vocalsBlob)
            put(COL_VOCAL_VERSION, analysis.vocalAnalysisVersion)
            put(COL_LOUDNESS_JSON, loudnessJson)
            put(COL_KEY_INDEX, analysis.keyIndex)
            put(COL_KEY_CONFIDENCE, if (analysis.keyConfidence.isFinite()) analysis.keyConfidence else 0f)
            put(COL_KEY_ANALYZED, if (analysis.keyAnalyzed) 1 else 0)
            put(COL_INTRO_KEY_INDEX, analysis.introKeyIndex)
            put(COL_INTRO_KEY_CONFIDENCE, if (analysis.introKeyConfidence.isFinite()) analysis.introKeyConfidence else 0f)
            put(COL_OUTRO_KEY_INDEX, analysis.outroKeyIndex)
            put(COL_OUTRO_KEY_CONFIDENCE, if (analysis.outroKeyConfidence.isFinite()) analysis.outroKeyConfidence else 0f)
            put(COL_SPECTRAL_CENTROID, if (analysis.spectralCentroid.isFinite()) analysis.spectralCentroid else -1f)
            put(COL_SPECTRAL_FLATNESS, if (analysis.spectralFlatness.isFinite()) analysis.spectralFlatness else -1f)
            put(COL_TIMBRE_ANALYZED, if (analysis.timbreAnalyzed) 1 else 0)
            put(COL_ANALYSIS_FAILED, if (analysis.analysisFailed) 1 else 0)
        }
    }

    private fun encodeVocalsBlob(sections: List<VocalSection>): ByteArray {
        val buf = ByteBuffer.allocate(5 + sections.size * 17).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(1) // format version
        buf.putInt(sections.size)
        for (s in sections) {
            buf.putLong(s.startMs)
            buf.putLong(s.endMs)
            val q = (s.score.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
            buf.put(q.toByte())
        }
        return buf.array()
    }

    private fun decodeVocalsBlob(blob: ByteArray): List<VocalSection> {
        if (blob.size < 5) return emptyList()
        val buf = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.get().toInt() != 1) return emptyList()
        val count = buf.getInt()
        if (count <= 0 || blob.size < 5 + count * 17) return emptyList()
        val result = ArrayList<VocalSection>(count)
        for (i in 0 until count) {
            val start = buf.getLong()
            val end = buf.getLong()
            val q = buf.get().toInt() and 0xFF
            if (end > start) {
                result += VocalSection(start, end, q / 255f)
            }
        }
        return result
    }

    private fun parseBeatsJson(json: String?): List<BeatSection> {
        if (json.isNullOrEmpty()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.getJSONObject(i)
                val bpm = obj.getDouble("bpm").toFloat()
                val confidence = obj.getDouble("confidence").toFloat()
                val start = obj.getLong("start")
                val end = obj.getLong("end")
                if (!bpm.isFinite() || bpm <= 0 || !confidence.isFinite() || end <= start) null
                else {
                    val times = obj.optJSONArray("times") ?: JSONArray()
                    val downbeatPhase = obj.optInt("downbeatPhase", 0).coerceIn(0, 3)
                    val downbeatConfidence = obj.optDouble("downbeatConfidence", 1.0).toFloat()
                        .takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
                    BeatSection(
                        start, end, bpm, confidence.coerceIn(0f, 1f),
                        (0 until times.length()).map { times.getLong(it) }.filter { it in start..end }.distinct().sorted(),
                        downbeatPhase,
                        downbeatConfidence
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseVocalsJson(json: String?): List<VocalSection> {
        if (json.isNullOrEmpty()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.getJSONObject(i)
                val score = obj.getDouble("score").toFloat()
                val start = obj.getLong("start")
                val end = obj.getLong("end")
                if (!score.isFinite() || end <= start) null
                else VocalSection(start, end, score.coerceIn(0f, 1f))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseLoudnessJson(json: String?): List<LoudnessSection> {
        if (json.isNullOrEmpty()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.getJSONObject(i)
                val lufs = obj.getDouble("lufs").toFloat()
                val peak = obj.getDouble("peak").toFloat()
                val start = obj.getLong("start")
                val end = obj.getLong("end")
                if (!lufs.isFinite() || !peak.isFinite() || peak <= 0f || end <= start) null
                else LoudnessSection(start, end, lufs, peak)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

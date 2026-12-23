package com.sona.player.playback

import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.pow

enum class ReplayGainMode {
    OFF,
    TRACK,
    ALBUM
}

data class ReplayGainInfo(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
) {
    val isEmpty: Boolean get() = trackGainDb == null && albumGainDb == null

    /**
     * Computes linear gain for the given [mode] and [preampDb], applying peak limiting
     * when the corresponding peak tag is present so positive preamp never clips.
     */
    fun computeLinearGain(mode: ReplayGainMode, preampDb: Float = 0f): Float? {
        if (mode == ReplayGainMode.OFF) return null
        val (gainDb, peak) = when (mode) {
            ReplayGainMode.ALBUM -> (albumGainDb ?: trackGainDb) to (albumPeak ?: trackPeak)
            ReplayGainMode.TRACK -> (trackGainDb ?: albumGainDb) to (trackPeak ?: albumPeak)
            ReplayGainMode.OFF -> return null
        }
        val db = gainDb ?: return null
        val safePreamp = preampDb.takeIf { it.isFinite() }?.coerceIn(-12f, 12f) ?: 0f
        var linear = 10.0.pow((db + safePreamp) / 20.0).toFloat()
        if (peak != null && peak.isFinite() && peak > 0f && linear * peak > 1f) {
            linear = 1f / peak
        }
        return linear.takeIf { it.isFinite() }?.coerceIn(0.1f, 2f)
    }
}

/**
 * Lightweight zero-dependency reader for REPLAYGAIN_* tags in MP3/ID3v2, FLAC/Ogg Vorbis comments,
 * and MP4/M4A freeform atoms. Results are cached in memory per file path.
 */
object ReplayGainParser {
    private const val MAX_HEADER_SCAN_BYTES = 512 * 1024
    private val cache = ConcurrentHashMap<String, ReplayGainInfo>()
    private val dbRegex = Regex("""([+-]?\d+(?:\.\d+)?)""")

    fun getOrParse(filePath: String): ReplayGainInfo {
        if (filePath.isBlank()) return ReplayGainInfo()
        cache[filePath]?.let { return it }
        val parsed = runCatching { parseFile(File(filePath)) }.getOrDefault(ReplayGainInfo())
        cache[filePath] = parsed
        return parsed
    }

    fun parseFile(file: File): ReplayGainInfo {
        if (!file.isFile || !file.canRead() || file.length() < 16L) return ReplayGainInfo()
        val ext = file.extension.lowercase()
        val tags = mutableMapOf<String, String>()
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(12)
            raf.readFully(header)
            when {
                header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte() ->
                    parseId3v2(raf, header, tags)
                header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() && header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte() ->
                    parseFlac(raf, tags)
                ext == "ogg" || ext == "opus" ||
                    (header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() && header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()) ->
                    scanAsciiKeyValues(raf, tags)
                ext == "m4a" || ext == "mp4" || ext == "aac" ||
                    (header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()) ->
                    scanMp4ReplayGain(raf, tags)
                else -> scanAsciiKeyValues(raf, tags)
            }
        }
        return fromRawTags(tags)
    }

    fun parseDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        return dbRegex.find(raw.trim())?.groupValues?.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() }
    }

    fun parsePeak(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        return raw.trim().toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
    }

    fun fromRawTags(tags: Map<String, String>): ReplayGainInfo {
        val norm = HashMap<String, String>(tags.size)
        for ((k, v) in tags) norm[k.trim().uppercase()] = v.trim()
        return ReplayGainInfo(
            trackGainDb = parseDb(norm["REPLAYGAIN_TRACK_GAIN"]),
            trackPeak = parsePeak(norm["REPLAYGAIN_TRACK_PEAK"]),
            albumGainDb = parseDb(norm["REPLAYGAIN_ALBUM_GAIN"]),
            albumPeak = parsePeak(norm["REPLAYGAIN_ALBUM_PEAK"])
        )
    }

    private fun parseId3v2(raf: RandomAccessFile, header: ByteArray, out: MutableMap<String, String>) {
        val versionMajor = header[3].toInt() and 0xFF
        val tagSize = syncSafeInt(header, 6)
        if (tagSize <= 0 || tagSize > 4 * 1024 * 1024) return
        val buf = ByteArray(min(tagSize, MAX_HEADER_SCAN_BYTES))
        raf.seek(10L)
        val read = raf.read(buf)
        if (read <= 10) return

        var pos = 0
        while (pos + 10 <= read) {
            if (buf[pos] == 0.toByte()) break
            val frameId = String(buf, pos, 4, StandardCharsets.ISO_8859_1)
            val frameSize = if (versionMajor >= 4) {
                syncSafeInt(buf, pos + 4)
            } else {
                bigEndianInt(buf, pos + 4)
            }
            if (frameSize <= 0 || pos + 10 + frameSize > read) break
            if (frameId == "TXXX" && frameSize > 2) {
                val encoding = buf[pos + 10].toInt() and 0xFF
                val payload = decodeId3String(buf, pos + 11, frameSize - 1, encoding)
                val sep = payload.indexOf('\u0000')
                if (sep > 0 && sep + 1 < payload.length) {
                    val key = payload.substring(0, sep).trim()
                    val value = payload.substring(sep + 1).trimEnd('\u0000').trim()
                    if (key.uppercase().startsWith("REPLAYGAIN_")) {
                        out[key] = value
                    }
                }
            }
            pos += 10 + frameSize
        }
    }

    private fun parseFlac(raf: RandomAccessFile, out: MutableMap<String, String>) {
        raf.seek(4L)
        val blockHeader = ByteArray(4)
        while (true) {
            if (raf.read(blockHeader) != 4) break
            val isLast = (blockHeader[0].toInt() and 0x80) != 0
            val blockType = blockHeader[0].toInt() and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)
            if (length < 0 || length > 4 * 1024 * 1024) break
            if (blockType == 4) { // VORBIS_COMMENT
                val data = ByteArray(length)
                raf.readFully(data)
                parseVorbisComments(data, out)
                break
            } else {
                raf.seek(raf.filePointer + length)
            }
            if (isLast) break
        }
    }

    internal fun parseVorbisComments(data: ByteArray, out: MutableMap<String, String>) {
        if (data.size < 8) return
        val vendorLen = littleEndianInt(data, 0)
        var pos = 4 + vendorLen
        if (pos + 4 > data.size || vendorLen < 0) return
        val count = littleEndianInt(data, pos)
        pos += 4
        if (count < 0 || count > 10_000) return
        for (i in 0 until count) {
            if (pos + 4 > data.size) break
            val len = littleEndianInt(data, pos)
            pos += 4
            if (len < 0 || pos + len > data.size) break
            val entry = String(data, pos, len, StandardCharsets.UTF_8)
            pos += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).trim()
                if (key.uppercase().startsWith("REPLAYGAIN_")) {
                    out[key] = entry.substring(eq + 1).trim()
                }
            }
        }
    }

    private fun scanAsciiKeyValues(raf: RandomAccessFile, out: MutableMap<String, String>) {
        val len = min(raf.length(), MAX_HEADER_SCAN_BYTES.toLong()).toInt()
        val buf = ByteArray(len)
        raf.seek(0L)
        val read = raf.read(buf)
        if (read <= 0) return
        val text = String(buf, 0, read, StandardCharsets.ISO_8859_1)
        val regex = Regex("""(REPLAYGAIN_(?:TRACK|ALBUM)_(?:GAIN|PEAK))=([+-]?\d+(?:\.\d+)?(?:\s*dB)?)""", RegexOption.IGNORE_CASE)
        for (m in regex.findAll(text)) {
            out[m.groupValues[1]] = m.groupValues[2]
        }
    }

    private fun scanMp4ReplayGain(raf: RandomAccessFile, out: MutableMap<String, String>) {
        val len = min(raf.length(), MAX_HEADER_SCAN_BYTES.toLong()).toInt()
        val buf = ByteArray(len)
        raf.seek(0L)
        val read = raf.read(buf)
        if (read <= 0) return
        val text = String(buf, 0, read, StandardCharsets.ISO_8859_1)
        val regex = Regex("""(REPLAYGAIN_(?:TRACK|ALBUM)_(?:GAIN|PEAK)).{0,24}?data.{4}([+-]?\d+(?:\.\d+)?(?:\s*dB)?)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        for (m in regex.findAll(text)) {
            out[m.groupValues[1]] = m.groupValues[2]
        }
    }

    private fun decodeId3String(buf: ByteArray, offset: Int, length: Int, encoding: Int): String = when (encoding) {
        1 -> String(buf, offset, length, StandardCharsets.UTF_16)
        2 -> String(buf, offset, length, StandardCharsets.UTF_16BE)
        3 -> String(buf, offset, length, StandardCharsets.UTF_8)
        else -> String(buf, offset, length, StandardCharsets.ISO_8859_1)
    }

    private fun syncSafeInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0x7F) shl 21) or
            ((b[offset + 1].toInt() and 0x7F) shl 14) or
            ((b[offset + 2].toInt() and 0x7F) shl 7) or
            (b[offset + 3].toInt() and 0x7F)

    private fun bigEndianInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    private fun littleEndianInt(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)
}

package com.sona.player.lyrics.parser

import com.sona.player.lyrics.model.LyricLine
import com.sona.player.lyrics.model.LyricWord
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.regex.Pattern

/**
 * Converters for word-by-word lyrics formats from NetEase (YRC), QQ Music (QRC), and Kugou (KRC)
 * into canonical Enhanced LRC (`.elrc`) so [LrcParser] and SQLite caching reuse one format.
 */
object EnhancedLrcFormats {

    // Kugou KRC XOR key (16 bytes, repeating)
    val KUGOU_KRC_KEY = byteArrayOf(
        0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
        0x51, 0x36, 0x31, 0x2d, 0xce.toByte(), 0xd2.toByte(), 0x6e, 0x69
    )

    private val LINE_PREFIX = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$")
    private val YRC_WORD = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)([^()]+)")
    private val QRC_WORD = Pattern.compile("([^()]+)\\((\\d+),(\\d+)\\)")
    private val KRC_WORD = Pattern.compile("<(\\d+),(\\d+),\\d+>([^<]+)")
    private val QRC_ATTR = Pattern.compile("LyricContent=\"([^\"]*)\"")

    /** Parses NetEase YRC (`[lineStart,lineDur](wordStart,wordDur,0)text...`) into canonical Enhanced LRC. */
    fun neteaseYrcToElrc(yrc: String): String? {
        val lines = mutableListOf<LyricLine>()
        for (raw in yrc.lineSequence()) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("{")) continue
            val m = LINE_PREFIX.matcher(trimmed)
            if (!m.matches()) continue
            val lineStart = m.group(1)?.toLongOrNull() ?: continue
            val body = m.group(3).orEmpty()
            val words = mutableListOf<LyricWord>()
            val wm = YRC_WORD.matcher(body)
            while (wm.find()) {
                val start = wm.group(1)?.toLongOrNull() ?: continue
                val dur = wm.group(2)?.toLongOrNull() ?: 0L
                val text = wm.group(3).orEmpty()
                if (text.isNotEmpty()) {
                    words.add(LyricWord(text = text, startMs = start, endMs = start + dur))
                }
            }
            if (words.isNotEmpty()) {
                lines.add(LyricLine(startMs = lineStart, text = words.joinToString("") { it.text }.trim(), words = words))
            }
        }
        return lines.takeIf { it.isNotEmpty() }?.let(::toEnhancedLrc)
    }

    /** Parses QQ Music QRC (`[lineStart,lineDur]word(wordStart,wordDur)...`) into canonical Enhanced LRC. */
    fun qqQrcToElrc(qrc: String): String? {
        val attrMatcher = QRC_ATTR.matcher(qrc)
        val content = if (attrMatcher.find()) unescapeXml(attrMatcher.group(1).orEmpty()) else qrc
        val lines = mutableListOf<LyricLine>()
        for (raw in content.lineSequence()) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val m = LINE_PREFIX.matcher(trimmed)
            if (!m.matches()) continue
            val lineStart = m.group(1)?.toLongOrNull() ?: continue
            val body = m.group(3).orEmpty()
            val words = mutableListOf<LyricWord>()
            val wm = QRC_WORD.matcher(body)
            while (wm.find()) {
                val text = wm.group(1).orEmpty()
                val start = wm.group(2)?.toLongOrNull() ?: continue
                val dur = wm.group(3)?.toLongOrNull() ?: 0L
                if (text.isNotEmpty()) {
                    words.add(LyricWord(text = text, startMs = start, endMs = start + dur))
                }
            }
            if (words.isNotEmpty()) {
                lines.add(LyricLine(startMs = lineStart, text = words.joinToString("") { it.text }.trim(), words = words))
            }
        }
        return lines.takeIf { it.isNotEmpty() }?.let(::toEnhancedLrc)
    }

    /** Decodes raw Kugou KRC bytes (`krc1` header + XOR + zlib) to UTF-8 text. */
    fun decodeKugouKrcBytes(raw: ByteArray): String? {
        if (raw.size <= 4) return null
        val hasHeader = raw[0] == 'k'.code.toByte() &&
            raw[1] == 'r'.code.toByte() &&
            raw[2] == 'c'.code.toByte() &&
            raw[3] == '1'.code.toByte()
        if (!hasHeader) return null
        val xored = ByteArray(raw.size - 4) { idx ->
            (raw[idx + 4].toInt() xor KUGOU_KRC_KEY[idx % KUGOU_KRC_KEY.size].toInt()).toByte()
        }
        return runCatching {
            InflaterInputStream(xored.inputStream(), Inflater()).use { stream ->
                val out = ByteArrayOutputStream()
                stream.copyTo(out)
                out.toString(Charsets.UTF_8.name())
            }
        }.getOrNull()
    }

    /** Parses decoded Kugou KRC text (`[lineStart,lineDur]<offset,dur,0>word...`) into canonical Enhanced LRC. */
    fun kugouKrcToElrc(krc: String): String? {
        val lines = mutableListOf<LyricLine>()
        for (raw in krc.lineSequence()) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val m = LINE_PREFIX.matcher(trimmed)
            if (!m.matches()) continue
            val lineStart = m.group(1)?.toLongOrNull() ?: continue
            val body = m.group(3).orEmpty()
            val words = mutableListOf<LyricWord>()
            val wm = KRC_WORD.matcher(body)
            while (wm.find()) {
                val offset = wm.group(1)?.toLongOrNull() ?: continue
                val dur = wm.group(2)?.toLongOrNull() ?: 0L
                val text = wm.group(3).orEmpty()
                if (text.isNotEmpty()) {
                    val start = lineStart + offset
                    words.add(LyricWord(text = text, startMs = start, endMs = start + dur))
                }
            }
            if (words.isNotEmpty()) {
                lines.add(LyricLine(startMs = lineStart, text = words.joinToString("") { it.text }.trim(), words = words))
            }
        }
        return lines.takeIf { it.isNotEmpty() }?.let(::toEnhancedLrc)
    }

    /** Serializes [lines] with word timings into canonical `.elrc` format. */
    fun toEnhancedLrc(lines: List<LyricLine>): String = buildString {
        for (line in lines) {
            append('[').append(formatTimestamp(line.startMs)).append(']')
            if (line.words.isEmpty()) {
                append(line.text)
            } else {
                for (word in line.words) {
                    append('<').append(formatTimestamp(word.startMs)).append('>').append(word.text)
                }
                val lastEnd = line.words.last().endMs
                append('<').append(formatTimestamp(lastEnd)).append('>')
            }
            append('\n')
        }
    }

    private fun formatTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return "%02d:%02d.%03d".format(minutes, seconds, millis)
    }

    private fun unescapeXml(value: String): String = value
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
}

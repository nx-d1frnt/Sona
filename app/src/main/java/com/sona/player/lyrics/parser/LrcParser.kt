package com.sona.player.lyrics.parser

import com.sona.player.lyrics.model.LyricLine
import com.sona.player.lyrics.model.LyricSource
import com.sona.player.lyrics.model.LyricWord
import com.sona.player.lyrics.model.TrackLyrics
import java.util.regex.Pattern

object LrcParser {

    private val LINE_TAG_PATTERN = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val WORD_TAG_PATTERN = Pattern.compile("<(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?>")
    private val OFFSET_PATTERN = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\]", Pattern.CASE_INSENSITIVE)
    private val VOICE_PREFIX_PATTERN = Pattern.compile("^\\s*(v[12]):\\s*", Pattern.CASE_INSENSITIVE)
    private val BG_TAG_PATTERN = Pattern.compile("\\[bg:(.*?)\\]", Pattern.CASE_INSENSITIVE)
    private val PAREN_BG_PATTERN = Pattern.compile("(\\([^()]{2,}\\)|（[^（）]{2,}）)")

    /**
     * Parses an LRC / Enhanced LRC string into structured [TrackLyrics], including
     * duet voice prefixes (`v1:` / `v2:`), `[bg:...]` backing vocal tags, and
     * parenthesized backing vocals `(...)` / `（...）`.
     */
    fun parse(
        songId: Long,
        lrcContent: String?,
        source: LyricSource = LyricSource.LOCAL_FILE,
        initialUserOffsetMs: Long = 0L
    ): TrackLyrics {
        if (lrcContent.isNullOrBlank()) {
            return TrackLyrics(songId = songId, lines = emptyList(), plainLyrics = null, isSynced = false, source = source)
        }

        var globalOffsetMs = 0L
        val parsedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<String>()

        for (rawLine in lrcContent.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            // Check metadata offset tag [offset:+/-ms]
            val offsetMatcher = OFFSET_PATTERN.matcher(trimmed)
            if (offsetMatcher.find()) {
                globalOffsetMs = offsetMatcher.group(1)?.toLongOrNull() ?: 0L
                continue
            }

            // Standalone [bg:...] line with no timestamp attaches to the previous lyric line
            if (trimmed.startsWith("[bg:", ignoreCase = true) && trimmed.endsWith("]") && parsedLines.isNotEmpty()) {
                val bgBody = trimmed.substring(4, trimmed.length - 1).trim()
                val (bgText, bgWords) = parseWordTimestamps(bgBody)
                if (bgText.isNotBlank()) {
                    val prev = parsedLines.last()
                    val shiftedBgWords = shiftWords(bgWords, globalOffsetMs)
                    val mergedText = listOfNotNull(prev.backgroundText, bgText).joinToString(" ").trim()
                    parsedLines[parsedLines.lastIndex] = prev.copy(
                        backgroundText = mergedText,
                        backgroundWords = prev.backgroundWords + shiftedBgWords
                    )
                }
                continue
            }

            // Check for line timestamps
            val lineMatcher = LINE_TAG_PATTERN.matcher(trimmed)
            val timestamps = mutableListOf<Long>()
            var lastTagEnd = 0

            while (lineMatcher.find()) {
                val min = lineMatcher.group(1)?.toLongOrNull() ?: 0L
                val sec = lineMatcher.group(2)?.toLongOrNull() ?: 0L
                val fracStr = lineMatcher.group(3)
                val ms = parseFractionToMs(fracStr)
                val totalMs = min * 60_000L + sec * 1_000L + ms
                timestamps.add(totalMs)
                lastTagEnd = lineMatcher.end()
            }

            if (timestamps.isNotEmpty()) {
                var lineBody = trimmed.substring(lastTagEnd).trim()

                // 1. Voice prefix (v1: / v2:)
                var isSecondaryVoice = false
                val voiceMatcher = VOICE_PREFIX_PATTERN.matcher(lineBody)
                if (voiceMatcher.find()) {
                    isSecondaryVoice = voiceMatcher.group(1).equals("v2", ignoreCase = true)
                    lineBody = lineBody.substring(voiceMatcher.end()).trim()
                }

                // 2. Inline [bg:...] tag extraction
                val bgChunks = mutableListOf<String>()
                val bgMatcher = BG_TAG_PATTERN.matcher(lineBody)
                val mainBodyBuilder = StringBuffer()
                while (bgMatcher.find()) {
                    val chunk = bgMatcher.group(1)?.trim().orEmpty()
                    if (chunk.isNotEmpty()) bgChunks.add(chunk)
                    bgMatcher.appendReplacement(mainBodyBuilder, "")
                }
                bgMatcher.appendTail(mainBodyBuilder)
                val bodyWithoutBgTag = mainBodyBuilder.toString().replace(Regex("\\s{2,}"), " ").trim()

                // Parse word timings from main body and [bg:...] chunks
                var (mainText, mainWords) = parseWordTimestamps(bodyWithoutBgTag)
                val inlineBgTexts = mutableListOf<String>()
                val inlineBgWords = mutableListOf<LyricWord>()
                for (chunk in bgChunks) {
                    val (bt, bw) = parseWordTimestamps(chunk)
                    if (bt.isNotBlank()) inlineBgTexts.add(bt)
                    inlineBgWords.addAll(bw)
                }

                var isBackground = false

                // If line contained ONLY [bg:...], treat the whole line as a background vocal line
                if (mainText.isBlank() && inlineBgTexts.isNotEmpty()) {
                    mainText = inlineBgTexts.joinToString(" ").trim()
                    mainWords = inlineBgWords.toList()
                    inlineBgTexts.clear()
                    inlineBgWords.clear()
                    isBackground = true
                }

                // 3. Parenthesized backing vocals (...) / （...）
                if (!isBackground && inlineBgTexts.isEmpty() && mainText.isNotEmpty()) {
                    val strippedParens = stripOuterParens(mainText)
                    if (strippedParens != null) {
                        mainText = strippedParens
                        mainWords = stripParensFromWords(mainWords)
                        isBackground = true
                    } else if (PAREN_BG_PATTERN.matcher(mainText).find()) {
                        if (mainWords.isNotEmpty()) {
                            val partitioned = partitionParenthesizedWords(mainWords)
                            if (partitioned.mainWords.isNotEmpty() && partitioned.bgWords.isNotEmpty()) {
                                mainWords = partitioned.mainWords
                                mainText = partitioned.mainWords.joinToString(" ") { it.text.trim() }.replace(Regex("\\s{2,}"), " ").trim()
                                inlineBgWords.addAll(partitioned.bgWords)
                                inlineBgTexts.add(
                                    partitioned.bgWords.joinToString(" ") { it.text.trim() }.replace(Regex("\\s{2,}"), " ").trim()
                                )
                            }
                        } else {
                            val pm = PAREN_BG_PATTERN.matcher(mainText)
                            val sb = StringBuffer()
                            val extracted = mutableListOf<String>()
                            while (pm.find()) {
                                val rawParen = pm.group(1).orEmpty()
                                val inner = rawParen.substring(1, rawParen.length - 1).trim()
                                if (inner.isNotEmpty()) extracted.add(inner)
                                pm.appendReplacement(sb, "")
                            }
                            pm.appendTail(sb)
                            val cleanedMain = sb.toString().replace(Regex("\\s{2,}"), " ").trim()
                            if (cleanedMain.isNotEmpty() && extracted.isNotEmpty()) {
                                mainText = cleanedMain
                                inlineBgTexts.addAll(extracted)
                            }
                        }
                    }
                }

                val bgTextFinal = inlineBgTexts.joinToString(" ").trim().takeIf { it.isNotEmpty() }

                for (ts in timestamps) {
                    val adjustedStartMs = (ts + globalOffsetMs).coerceAtLeast(0L)
                    parsedLines.add(
                        LyricLine(
                            startMs = adjustedStartMs,
                            text = mainText,
                            words = shiftWords(mainWords, globalOffsetMs),
                            isSecondaryVoice = isSecondaryVoice,
                            isBackground = isBackground,
                            backgroundText = bgTextFinal,
                            backgroundWords = shiftWords(inlineBgWords, globalOffsetMs)
                        )
                    )
                }
            } else {
                // If it's not a known header like [ti:...], treat as plain lyric line
                if (!trimmed.startsWith("[") || !trimmed.contains("]")) {
                    plainLines.add(trimmed)
                }
            }
        }

        return if (parsedLines.isNotEmpty()) {
            parsedLines.sortBy { it.startMs }
            TrackLyrics(
                songId = songId,
                lines = parsedLines,
                plainLyrics = parsedLines.joinToString("\n") { line ->
                    if (!line.backgroundText.isNullOrBlank()) "${line.text} (${line.backgroundText})" else line.text
                },
                isSynced = true,
                userOffsetMs = initialUserOffsetMs,
                source = source
            )
        } else {
            val plainText = if (plainLines.isNotEmpty()) plainLines.joinToString("\n") else lrcContent.trim()
            TrackLyrics(
                songId = songId,
                lines = emptyList(),
                plainLyrics = plainText,
                isSynced = false,
                userOffsetMs = initialUserOffsetMs,
                source = source
            )
        }
    }

    private fun shiftWords(words: List<LyricWord>, offsetMs: Long): List<LyricWord> =
        if (offsetMs == 0L || words.isEmpty()) words
        else words.map {
            it.copy(
                startMs = (it.startMs + offsetMs).coerceAtLeast(0L),
                endMs = (it.endMs + offsetMs).coerceAtLeast(0L)
            )
        }

    private fun stripOuterParens(text: String): String? {
        val t = text.trim()
        val isAscii = t.length >= 4 && t.startsWith("(") && t.endsWith(")") && t.indexOf(')', 1) == t.length - 1
        val isFullWidth = t.length >= 4 && t.startsWith("（") && t.endsWith("）") && t.indexOf('）', 1) == t.length - 1
        return if (isAscii || isFullWidth) t.substring(1, t.length - 1).trim().takeIf { it.isNotEmpty() } else null
    }

    private fun stripParensFromWords(words: List<LyricWord>): List<LyricWord> {
        if (words.isEmpty()) return words
        return words.mapIndexed { idx, w ->
            var txt = w.text
            if (idx == 0) txt = txt.trimStart().removePrefix("(").removePrefix("（")
            if (idx == words.lastIndex) txt = txt.trimEnd().removeSuffix(")").removeSuffix("）")
            w.copy(text = txt)
        }.filter { it.text.isNotBlank() }
    }

    private data class PartitionedWords(val mainWords: List<LyricWord>, val bgWords: List<LyricWord>)

    private fun partitionParenthesizedWords(words: List<LyricWord>): PartitionedWords {
        val main = mutableListOf<LyricWord>()
        val bg = mutableListOf<LyricWord>()
        var inParen = false
        for (word in words) {
            val trimmed = word.text.trim()
            val startsParen = trimmed.startsWith("(") || trimmed.startsWith("（")
            val endsParen = trimmed.endsWith(")") || trimmed.endsWith("）")
            if (inParen || startsParen) {
                val clean = trimmed
                    .removePrefix("(").removePrefix("（")
                    .removeSuffix(")").removeSuffix("）")
                    .trim()
                if (clean.isNotEmpty()) {
                    bg.add(word.copy(text = clean))
                }
                inParen = if (startsParen && endsParen) false else !endsParen
            } else {
                main.add(word)
            }
        }
        return PartitionedWords(main, bg)
    }

    /**
     * Parses inline word tags like `<00:12.34> word <00:13.00>`
     */
    private fun parseWordTimestamps(lineBody: String): Pair<String, List<LyricWord>> {
        val wordMatcher = WORD_TAG_PATTERN.matcher(lineBody)
        if (!wordMatcher.find()) {
            return Pair(lineBody, emptyList())
        }

        wordMatcher.reset()
        val words = mutableListOf<LyricWord>()
        val textBuilder = StringBuilder()

        var currentStartMs: Long? = null
        var lastIndex = 0

        while (wordMatcher.find()) {
            val matchStart = wordMatcher.start()
            val matchEnd = wordMatcher.end()

            val textBetween = lineBody.substring(lastIndex, matchStart).trim()
            if (textBetween.isNotEmpty() && currentStartMs != null) {
                val min = wordMatcher.group(1)?.toLongOrNull() ?: 0L
                val sec = wordMatcher.group(2)?.toLongOrNull() ?: 0L
                val ms = parseFractionToMs(wordMatcher.group(3))
                val nextMs = min * 60_000L + sec * 1_000L + ms

                words.add(LyricWord(text = textBetween, startMs = currentStartMs, endMs = nextMs))
                textBuilder.append(textBetween).append(" ")
            }

            val min = wordMatcher.group(1)?.toLongOrNull() ?: 0L
            val sec = wordMatcher.group(2)?.toLongOrNull() ?: 0L
            val ms = parseFractionToMs(wordMatcher.group(3))
            currentStartMs = min * 60_000L + sec * 1_000L + ms
            lastIndex = matchEnd
        }

        val trailingText = lineBody.substring(lastIndex).trim()
        if (trailingText.isNotEmpty() && currentStartMs != null) {
            words.add(LyricWord(text = trailingText, startMs = currentStartMs, endMs = currentStartMs + 600L))
            textBuilder.append(trailingText)
        }

        val cleanText = textBuilder.toString().trim()
        return Pair(if (cleanText.isNotEmpty()) cleanText else lineBody, words)
    }

    private fun parseFractionToMs(fracStr: String?): Long {
        if (fracStr.isNullOrEmpty()) return 0L
        return when (fracStr.length) {
            1 -> fracStr.toLong() * 100L
            2 -> fracStr.toLong() * 10L
            else -> fracStr.take(3).toLong()
        }
    }
}

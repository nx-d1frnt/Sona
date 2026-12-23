package com.sona.player.lyrics.parser

import com.sona.player.lyrics.model.LyricSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun testStandardLrcParsing() {
        val lrc = """
            [ti:Test Song]
            [ar:Test Artist]
            [00:05.50]First line of lyrics
            [00:10.20]Second line of lyrics
            [01:00.00]Third line after one minute
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, lrc, LyricSource.LOCAL_FILE)
        assertTrue(lyrics.isSynced)
        assertEquals(3, lyrics.lines.size)
        assertEquals(5500L, lyrics.lines[0].startMs)
        assertEquals("First line of lyrics", lyrics.lines[0].text)
        assertEquals(10200L, lyrics.lines[1].startMs)
        assertEquals("Second line of lyrics", lyrics.lines[1].text)
        assertEquals(60000L, lyrics.lines[2].startMs)
    }

    @Test
    fun testWordByWordEnhancedLrc() {
        val lrc = """
            [00:02.00]<00:02.00>Never <00:02.50>gonna <00:03.00>give <00:03.50>you <00:04.00>up
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, lrc, LyricSource.LRCLIB)
        assertTrue(lyrics.isSynced)
        assertEquals(1, lyrics.lines.size)
        val line = lyrics.lines[0]
        assertEquals("Never gonna give you up", line.text)
        assertEquals(5, line.words.size)
        assertEquals("Never", line.words[0].text)
        assertEquals(2000L, line.words[0].startMs)
        assertEquals(2500L, line.words[0].endMs)
    }

    @Test
    fun testGlobalOffsetTag() {
        val lrc = """
            [offset:+500]
            [00:02.00]Line with half second offset
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, lrc, LyricSource.LOCAL_FILE)
        assertEquals(2500L, lyrics.lines[0].startMs)
    }

    @Test
    fun testFindActiveLineIndex() {
        val lrc = """
            [00:05.00]Line 1
            [00:10.00]Line 2
            [00:20.00]Line 3
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, lrc, LyricSource.LOCAL_FILE)
        assertEquals(-1, lyrics.findActiveLineIndex(4999L))
        assertEquals(0, lyrics.findActiveLineIndex(5000L))
        assertEquals(0, lyrics.findActiveLineIndex(7000L))
        assertEquals(1, lyrics.findActiveLineIndex(10000L))
        assertEquals(1, lyrics.findActiveLineIndex(15000L))
        assertEquals(2, lyrics.findActiveLineIndex(25000L))

        // Test with user offset (+1000ms delay: lyrics should trigger 1s later)
        val offsetLyrics = lyrics.copy(userOffsetMs = 1000L)
        assertEquals(-1, offsetLyrics.findActiveLineIndex(5500L))
        assertEquals(0, offsetLyrics.findActiveLineIndex(6000L))
    }

    @Test
    fun testPlainLyricsFallback() {
        val plain = """
            Line without timestamps
            Another plain line
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, plain, LyricSource.LOCAL_FILE)
        assertFalse(lyrics.isSynced)
        assertEquals(0, lyrics.lines.size)
        assertEquals(plain, lyrics.plainLyrics)
    }

    @Test
    fun testSecondaryVoicePrefix() {
        val lrc = """
            [00:05.00]v1: First singer line
            [00:08.00]v2: Second singer line
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, lrc, LyricSource.LOCAL_FILE)
        assertEquals(2, lyrics.lines.size)
        assertFalse(lyrics.lines[0].isSecondaryVoice)
        assertEquals("First singer line", lyrics.lines[0].text)
        assertTrue(lyrics.lines[1].isSecondaryVoice)
        assertEquals("Second singer line", lyrics.lines[1].text)
    }

    @Test
    fun testBgTagInlineAndStandalone() {
        val lrc = """
            [00:05.00]Hold on [bg:<00:06.00>oh <00:06.50>yeah <00:07.00>]
            [00:08.00]Keep going
            [bg:<00:09.00>don't <00:09.40>stop <00:09.80>]
            [00:10.00][bg:ooh ah]
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, lrc, LyricSource.LOCAL_FILE)
        assertEquals(3, lyrics.lines.size)

        assertEquals("Hold on", lyrics.lines[0].text)
        assertEquals("oh yeah", lyrics.lines[0].backgroundText)
        assertEquals(2, lyrics.lines[0].backgroundWords.size)
        assertEquals(6000L, lyrics.lines[0].backgroundWords[0].startMs)

        assertEquals("Keep going", lyrics.lines[1].text)
        assertEquals("don't stop", lyrics.lines[1].backgroundText)
        assertEquals(2, lyrics.lines[1].backgroundWords.size)

        assertTrue(lyrics.lines[2].isBackground)
        assertEquals("ooh ah", lyrics.lines[2].text)
    }

    @Test
    fun testParenthesizedBackingVocals() {
        val lrc = """
            [00:04.00]<00:04.00>Fly <00:04.50>away <00:05.00>(so <00:05.50>high) <00:06.00>
            [00:07.00](echo in the dark)
            [00:10.00]We rise (together)
        """.trimIndent()

        val lyrics = LrcParser.parse(1L, lrc, LyricSource.LOCAL_FILE)
        assertEquals(3, lyrics.lines.size)

        assertEquals("Fly away", lyrics.lines[0].text)
        assertEquals(2, lyrics.lines[0].words.size)
        assertEquals("so high", lyrics.lines[0].backgroundText)
        assertEquals(2, lyrics.lines[0].backgroundWords.size)
        assertEquals(5000L, lyrics.lines[0].backgroundWords[0].startMs)

        assertTrue(lyrics.lines[1].isBackground)
        assertEquals("echo in the dark", lyrics.lines[1].text)

        assertEquals("We rise", lyrics.lines[2].text)
        assertEquals("together", lyrics.lines[2].backgroundText)
    }
}

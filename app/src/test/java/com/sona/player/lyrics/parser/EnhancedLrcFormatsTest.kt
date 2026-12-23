package com.sona.player.lyrics.parser

import com.sona.player.lyrics.model.LyricSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream

class EnhancedLrcFormatsTest {

    @Test
    fun neteaseYrcConvertsAndParsesWordByWord() {
        val yrc = """
            {"t":0,"c":[{"tx":"meta"}]}
            [1000,2000](1000,500,0)Hello (1500,600,0)world
        """.trimIndent()
        val elrc = EnhancedLrcFormats.neteaseYrcToElrc(yrc)
        assertNotNull(elrc)
        val parsed = LrcParser.parse(1L, elrc, LyricSource.NETEASE)
        assertTrue(parsed.isSynced)
        assertEquals(1, parsed.lines.size)
        assertEquals(2, parsed.lines[0].words.size)
        assertEquals("Hello", parsed.lines[0].words[0].text)
        assertEquals(1000L, parsed.lines[0].words[0].startMs)
        assertEquals(1500L, parsed.lines[0].words[0].endMs)
        assertEquals("world", parsed.lines[0].words[1].text)
        assertEquals(2100L, parsed.lines[0].words[1].endMs)
    }

    @Test
    fun qqQrcUnwrapsXmlAndConvertsWordByWord() {
        val qrc = """<?xml version="1.0"?><QrcInfos><LyricInfo><Lyric_1 LyricContent="[2000,1500]Stay(2000,700) tuned(2700,800)"/></LyricInfo></QrcInfos>"""
        val elrc = EnhancedLrcFormats.qqQrcToElrc(qrc)
        assertNotNull(elrc)
        val parsed = LrcParser.parse(2L, elrc, LyricSource.QQ_MUSIC)
        assertEquals(1, parsed.lines.size)
        assertEquals(2, parsed.lines[0].words.size)
        assertEquals("Stay", parsed.lines[0].words[0].text)
        assertEquals(2000L, parsed.lines[0].words[0].startMs)
        assertEquals(2700L, parsed.lines[0].words[0].endMs)
        assertEquals("tuned", parsed.lines[0].words[1].text)
        assertEquals(3500L, parsed.lines[0].words[1].endMs)
    }

    @Test
    fun kugouKrcDecodesHeaderXorZlibAndParsesWords() {
        val sampleKrc = "[ar:Artist]\n[5000,1800]<0,600,0>Good <600,1200,0>morning\n"
        val deflated = ByteArrayOutputStream().also { out ->
            DeflaterOutputStream(out).use { it.write(sampleKrc.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        val encoded = ByteArray(4 + deflated.size)
        "krc1".toByteArray(Charsets.US_ASCII).copyInto(encoded, 0)
        for (i in deflated.indices) {
            encoded[4 + i] = (deflated[i].toInt() xor EnhancedLrcFormats.KUGOU_KRC_KEY[i % EnhancedLrcFormats.KUGOU_KRC_KEY.size].toInt()).toByte()
        }

        val decoded = EnhancedLrcFormats.decodeKugouKrcBytes(encoded)
        assertEquals(sampleKrc, decoded)
        val elrc = EnhancedLrcFormats.kugouKrcToElrc(decoded!!)
        assertNotNull(elrc)
        val parsed = LrcParser.parse(3L, elrc, LyricSource.KUGOU)
        assertEquals(1, parsed.lines.size)
        assertEquals(2, parsed.lines[0].words.size)
        assertEquals(5000L, parsed.lines[0].words[0].startMs)
        assertEquals(5600L, parsed.lines[0].words[0].endMs)
        assertEquals(5600L, parsed.lines[0].words[1].startMs)
        assertEquals(6800L, parsed.lines[0].words[1].endMs)
    }
}

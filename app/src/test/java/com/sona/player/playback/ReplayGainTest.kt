package com.sona.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class ReplayGainTest {

    @Test
    fun parsesDbAndPeakStrings() {
        assertEquals(-6.23f, ReplayGainParser.parseDb("-6.23 dB")!!, 1e-3f)
        assertEquals(2.5f, ReplayGainParser.parseDb("+2.50dB")!!, 1e-3f)
        assertEquals(0.98812f, ReplayGainParser.parsePeak("0.98812")!!, 1e-5f)
        assertNull(ReplayGainParser.parsePeak("0"))
        assertNull(ReplayGainParser.parseDb("invalid"))
    }

    @Test
    fun computesTrackAndAlbumGainWithPreamp() {
        val info = ReplayGainInfo(
            trackGainDb = -6.0f,
            trackPeak = 0.9f,
            albumGainDb = -3.0f,
            albumPeak = 0.8f
        )

        assertNull(info.computeLinearGain(ReplayGainMode.OFF))

        val trackGain = info.computeLinearGain(ReplayGainMode.TRACK, preampDb = 0f)
        assertNotNull(trackGain)
        assertEquals(0.501f, trackGain!!, 0.01f)

        val albumGain = info.computeLinearGain(ReplayGainMode.ALBUM, preampDb = 0f)
        assertNotNull(albumGain)
        assertEquals(0.708f, albumGain!!, 0.01f)
    }

    @Test
    fun peakLimitsPositivePreampToAvoidClipping() {
        val info = ReplayGainInfo(trackGainDb = 0f, trackPeak = 0.8f)
        val limited = info.computeLinearGain(ReplayGainMode.TRACK, preampDb = 12f)
        assertNotNull(limited)
        assertEquals(1f / 0.8f, limited!!, 0.001f)
    }

    @Test
    fun parsesVorbisCommentBlock() {
        val out = ByteArrayOutputStream()
        fun writeLeInt(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        val vendor = "sona".toByteArray(StandardCharsets.UTF_8)
        writeLeInt(vendor.size)
        out.write(vendor)
        val comments = listOf(
            "TITLE=Test",
            "REPLAYGAIN_TRACK_GAIN=-5.40 dB",
            "REPLAYGAIN_TRACK_PEAK=0.95"
        )
        writeLeInt(comments.size)
        for (c in comments) {
            val b = c.toByteArray(StandardCharsets.UTF_8)
            writeLeInt(b.size)
            out.write(b)
        }

        val parsed = mutableMapOf<String, String>()
        ReplayGainParser.parseVorbisComments(out.toByteArray(), parsed)
        val info = ReplayGainParser.fromRawTags(parsed)
        assertEquals(-5.40f, info.trackGainDb!!, 1e-3f)
        assertEquals(0.95f, info.trackPeak!!, 1e-3f)
    }
}

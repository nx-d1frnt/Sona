package com.sona.player.automix

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class KaldiFbankTest {
    @Test
    fun frameCountMatchesKaldiSnipEdges() {
        assertEquals(0, KaldiFbank.frameCount(0))
        assertEquals(0, KaldiFbank.frameCount(399))
        assertEquals(1, KaldiFbank.frameCount(400))
        assertEquals(1, KaldiFbank.frameCount(559))
        assertEquals(2, KaldiFbank.frameCount(560))
        assertEquals(8, KaldiFbank.frameCount(1600))
        assertEquals(98, KaldiFbank.frameCount(16_000))
    }

    @Test
    fun extractMatchesKaldiNativeFbankReference() {
        val wave = FloatArray(1600) { i ->
            val t = i / 16_000.0
            (0.25 * sin(2.0 * PI * 310.0 * t) + 0.15 * sin(2.0 * PI * 1250.0 * t)).toFloat()
        }
        val feat = KaldiFbank.extract(wave)
        assertEquals(8 * KaldiFbank.NUM_BINS, feat.size)

        val expectedFrame0 = floatArrayOf(
            12.73942f, 11.24570f, 11.62788f, 11.42583f, 10.83981f,
            12.20989f, 14.44261f, 16.38409f, 19.01545f, 22.33961f
        )
        assertArrayEquals(expectedFrame0, feat.copyOfRange(0, 10), 1e-3f)

        val expectedFrame5Bins20To30 = floatArrayOf(
            8.77024f, 9.33954f, 8.66725f, 8.49803f, 10.23439f,
            10.57229f, 10.72230f, 13.06322f, 13.30524f, 16.81632f
        )
        val f5Offset = 5 * KaldiFbank.NUM_BINS
        assertArrayEquals(expectedFrame5Bins20To30, feat.copyOfRange(f5Offset + 20, f5Offset + 30), 1e-3f)
    }
}

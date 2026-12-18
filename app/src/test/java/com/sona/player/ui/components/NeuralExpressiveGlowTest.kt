package com.sona.player.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuralExpressiveGlowTest {

    @Test
    fun `neuralGlowColors returns 5 opaque stops with matching endpoints`() {
        val primary = Color(0xFF4F8CFF)
        val secondary = Color(0xFFE06BFF)

        val colors = neuralGlowColors(primary, secondary)

        assertEquals(5, colors.size)
        assertEquals(colors.first(), colors.last())
        assertTrue(colors.all { it.alpha == 1f })
    }

    @Test
    fun `neuralGlowColors produces distinct hue-shifted bridge for identical or grayscale colors`() {
        val gray = Color(0.5f, 0.5f, 0.5f, 1f)
        val grayColors = neuralGlowColors(gray, gray)
        assertNotEquals(grayColors[2], grayColors[3])

        val sameAccent = Color(0xFF33AAFF)
        val sameColors = neuralGlowColors(sameAccent, sameAccent)
        assertNotEquals(sameColors[2], sameColors[3])
    }

    @Test
    fun `neuralActivationEnvelope blooms to peak and dissolves cleanly to zero`() {
        assertEquals(0f, neuralActivationEnvelope(0f), 0.0001f)
        assertEquals(0f, neuralActivationEnvelope(1f), 0.0001f)
        assertEquals(0f, neuralActivationEnvelope(-0.2f), 0.0001f)
        assertEquals(0f, neuralActivationEnvelope(1.5f), 0.0001f)

        val peak = neuralActivationEnvelope(0.16f)
        val midHold = neuralActivationEnvelope(0.45f)
        val tail = neuralActivationEnvelope(0.90f)

        assertTrue(peak >= 0.95f)
        assertTrue(midHold in 0.7f..1.0f)
        assertTrue(tail in 0.01f..0.4f)
    }
}

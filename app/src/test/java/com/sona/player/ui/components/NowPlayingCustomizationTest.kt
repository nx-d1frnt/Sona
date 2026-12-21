package com.sona.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingCustomizationTest {

    @Test
    fun parallaxBias_mapsProgressFromLeftToRightAndClamps() {
        assertEquals(-0.85f, computeCoverParallaxBias(0f), 1e-4f)
        assertEquals(0f, computeCoverParallaxBias(0.5f), 1e-4f)
        assertEquals(0.85f, computeCoverParallaxBias(1f), 1e-4f)
        assertEquals(-0.85f, computeCoverParallaxBias(-0.4f), 1e-4f)
        assertEquals(0.85f, computeCoverParallaxBias(1.5f), 1e-4f)
    }

    @Test
    fun parallaxBias_nonFiniteReturnsLeftEdge() {
        assertEquals(-0.85f, computeCoverParallaxBias(Float.NaN), 1e-4f)
        assertEquals(-0.85f, computeCoverParallaxBias(Float.POSITIVE_INFINITY), 1e-4f)
        assertEquals(-0.85f, computeCoverParallaxBias(Float.NEGATIVE_INFINITY), 1e-4f)
    }

    @Test
    fun parallaxTranslationX_mapsLeftToRightAndHandlesInvalidShift() {
        assertEquals(85f, computeCoverParallaxTranslationX(0f, 100f), 1e-4f)
        assertEquals(0f, computeCoverParallaxTranslationX(0.5f, 100f), 1e-4f)
        assertEquals(-85f, computeCoverParallaxTranslationX(1f, 100f), 1e-4f)
        assertEquals(0f, computeCoverParallaxTranslationX(0.5f, 0f), 1e-4f)
        assertEquals(0f, computeCoverParallaxTranslationX(0.2f, -10f), 1e-4f)
        assertEquals(0f, computeCoverParallaxTranslationX(0.2f, Float.NaN), 1e-4f)
    }

    @Test
    fun kenBurnsScale_interpolatesAndClamps() {
        assertEquals(1.0f, computeCoverKenBurnsScale(0f), 1e-4f)
        assertEquals(1.08f, computeCoverKenBurnsScale(0.5f), 1e-4f)
        assertEquals(1.16f, computeCoverKenBurnsScale(1f), 1e-4f)
        assertEquals(1.0f, computeCoverKenBurnsScale(-0.2f), 1e-4f)
        assertEquals(1.16f, computeCoverKenBurnsScale(1.8f), 1e-4f)
    }

    @Test
    fun kenBurnsScale_nonFiniteReturnsUnscaled() {
        assertEquals(1.0f, computeCoverKenBurnsScale(Float.NaN), 1e-4f)
        assertEquals(1.0f, computeCoverKenBurnsScale(Float.POSITIVE_INFINITY), 1e-4f)
        assertEquals(1.0f, computeCoverKenBurnsScale(Float.NEGATIVE_INFINITY), 1e-4f)
    }
}

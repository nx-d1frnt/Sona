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

    @Test
    fun predictCoverProgress_advancesWithSpeedAndClamps() {
        assertEquals(0.21f, predictCoverProgress(0.2f, 1.0f, 100_000L, 1.0f), 1e-5f)
        assertEquals(0.22f, predictCoverProgress(0.2f, 1.0f, 100_000L, 2.0f), 1e-5f)
        assertEquals(1.0f, predictCoverProgress(0.95f, 10.0f, 100_000L, 1.0f), 1e-5f)
        assertEquals(0.4f, predictCoverProgress(0.4f, 0.5f, 0L, 1.0f), 1e-5f)
        assertEquals(0.4f, predictCoverProgress(0.4f, -1.0f, 100_000L, 1.0f), 1e-5f)
        assertEquals(0.4f, predictCoverProgress(0.4f, Float.NaN, 100_000L, 1.0f), 1e-5f)
        assertEquals(0.01f, predictCoverProgress(Float.NaN, 1.0f, 100_000L, 1.0f), 1e-5f)
    }

    @Test
    fun stepSmoothCoverProgress_movesSmoothlySnapsAndHandlesInvalidInputs() {
        val stepped = stepSmoothCoverProgress(0.2f, 0.5f, 0.016f, 8f)
        assert(stepped > 0.2f && stepped < 0.5f) { "Expected stepped value in (0.2, 0.5), got $stepped" }
        assertEquals(0.5f, stepSmoothCoverProgress(0.499995f, 0.5f, 0.016f, 8f), 1e-6f)
        assertEquals(0.5f, stepSmoothCoverProgress(0.2f, 0.5f, 0f, 8f), 1e-6f)
        assertEquals(0.5f, stepSmoothCoverProgress(Float.NaN, 0.5f, 0.016f, 8f), 1e-6f)
        val towardZero = stepSmoothCoverProgress(0.2f, Float.NaN, 0.016f, 8f)
        assert(towardZero > 0f && towardZero < 0.2f) { "Expected value moving toward 0, got $towardZero" }
    }
}

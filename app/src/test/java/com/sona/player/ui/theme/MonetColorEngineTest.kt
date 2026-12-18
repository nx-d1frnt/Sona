package com.sona.player.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test

class MonetColorEngineTest {

    @Test
    fun lightExpressiveSchemeUsesLightSurfaceAndHighContrastForegrounds() {
        val scheme = MonetColorEngine.generateLightExpressiveScheme(0xFF4F6BFF.toInt())

        val surfaceTone = MonetColorEngine.argbToHct(scheme.surfaceContainer)[2]
        val onPrimaryContainerTone = MonetColorEngine.argbToHct(scheme.onPrimaryContainer)[2]
        val onPrimaryTone = MonetColorEngine.argbToHct(scheme.onPrimary)[2]

        assertTrue("Expected light surfaceContainer tone > 85, got $surfaceTone", surfaceTone > 85.0)
        assertTrue("Expected dark onPrimaryContainer tone < 25, got $onPrimaryContainerTone", onPrimaryContainerTone < 25.0)
        assertTrue("Expected light onPrimary tone > 95, got $onPrimaryTone", onPrimaryTone > 95.0)
    }

    @Test
    fun darkExpressiveSchemeUsesDarkSurfaceAndLightContainerText() {
        val scheme = MonetColorEngine.generateDarkExpressiveScheme(0xFF4F6BFF.toInt())

        val surfaceTone = MonetColorEngine.argbToHct(scheme.surfaceContainer)[2]
        val onPrimaryContainerTone = MonetColorEngine.argbToHct(scheme.onPrimaryContainer)[2]

        assertTrue("Expected dark surfaceContainer tone < 25, got $surfaceTone", surfaceTone < 25.0)
        assertTrue("Expected light onPrimaryContainer tone > 85, got $onPrimaryContainerTone", onPrimaryContainerTone > 85.0)
    }
}

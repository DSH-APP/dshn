package dev.dshn.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tokens and colours from the UI standard (§2–§4), including the small-text contrast rule. */
class DshnTokensTest {

    @Test
    fun spacingIsAFourDpGrid() {
        assertEquals(
            listOf(4.dp, 8.dp, 12.dp, 16.dp, 20.dp, 24.dp, 32.dp),
            listOf(DshnSpace.X1, DshnSpace.X2, DshnSpace.X3, DshnSpace.X4, DshnSpace.X5, DshnSpace.X6, DshnSpace.X8)
        )
        assertEquals(16.dp, DshnSpace.ScreenEdge)
        assertEquals(48.dp, DshnSpace.TouchTarget)
    }

    @Test
    fun radiiAreFiveSteps() {
        assertEquals(
            listOf(8.dp, 12.dp, 16.dp, 22.dp, 28.dp),
            listOf(DshnRadius.XS, DshnRadius.S, DshnRadius.M, DshnRadius.L, DshnRadius.XL)
        )
    }

    @Test
    fun extraTextStyles() {
        assertEquals(11.sp, DshnType.LabelSmall.fontSize)
        assertEquals(14.sp, DshnType.LabelSmall.lineHeight)
        assertEquals(12.sp, DshnType.CodeSmall.fontSize)
        assertEquals(18.sp, DshnType.CodeSmall.lineHeight)
        assertEquals(14.sp, DshnType.NumberMedium.fontSize)
        assertEquals(20.sp, DshnType.NumberMedium.lineHeight)
        assertEquals("tnum", DshnType.NumberMedium.fontFeatureSettings)
        assertEquals("tnum", DshnType.CodeSmall.fontFeatureSettings)
    }

    @Test
    fun lightPalettesMatchTheStandard() {
        val light = dshnLightPalette(dark = false)
        assertEquals(Color(0xFF4D6BFE), light.live)
        assertEquals(Color(0xFF1BB8C9), light.liveTail)
        assertEquals(Color(0xFF7A5AF8), light.think)
        assertEquals(Color(0xFF5B3FD9), light.thinkText)
        assertEquals(Color(0xFFD97706), light.wait)
        assertEquals(Color(0xFF16A34A), light.done)
        assertEquals(Color(0xFFE5484D), light.failed)
        assertEquals(Color(0xFF3D5AF1), light.brandText)
        assertEquals(0.38f, light.glowAlpha, 0f)

        val dark = dshnLightPalette(dark = true)
        assertEquals(Color(0xFF7C93FF), dark.live)
        assertEquals(Color(0xFF5ED9C6), dark.liveTail)
        assertEquals(Color(0xFFA48BFF), dark.think)
        assertEquals(Color(0xFFC4B5FF), dark.thinkText)
        assertEquals(Color(0xFFFBBF24), dark.wait)
        assertEquals(Color(0xFF4ADE80), dark.done)
        assertEquals(Color(0xFFFF6B6F), dark.failed)
        assertEquals(0.62f, dark.glowAlpha, 0f)
    }

    @Test
    fun contextRingTurnsAmberAt80AndRedAt95() {
        val p = dshnLightPalette(dark = false)
        val brand = Color(0xFF4D6BFE)
        assertEquals(brand, DshnLight.contextRingColor(0.799f, p, brand))
        assertEquals(p.wait, DshnLight.contextRingColor(0.80f, p, brand))
        assertEquals(p.wait, DshnLight.contextRingColor(0.949f, p, brand))
        assertEquals(p.failed, DshnLight.contextRingColor(0.95f, p, brand))
        assertEquals(p.failed, DshnLight.contextRingColor(1f, p, brand))
    }

    @Test
    fun contrastRatioMatchesKnownValues() {
        assertEquals(21.0, DshnLight.contrastRatio(Color.Black, Color.White), 0.05)
        assertEquals(1.0, DshnLight.contrastRatio(Color.White, Color.White), 0.001)
        // Values quoted in the standard's §2 table.
        assertEquals(2.85, DshnLight.contrastRatio(Color(0xFFD97706), Color(0xFFFFF1D6)), 0.02)
        assertEquals(4.33, DshnLight.contrastRatio(Color.White, Color(0xFF4D6BFE)), 0.02)
    }

    @Test
    fun smallTextColoursReachFourAndAHalf() {
        val white = Color.White
        val light = dshnLightPalette(dark = false)
        val dark = dshnLightPalette(dark = true)
        val darkSurface = Color(0xFF18191E)
        assertAtLeast(4.5, DshnLight.contrastRatio(light.thinkText, light.think.copy(alpha = 0.09f), white))
        assertAtLeast(4.5, DshnLight.contrastRatio(light.brandText, white))
        assertAtLeast(4.5, DshnLight.contrastRatio(light.brandText, Color(0xFF4D6BFE).copy(alpha = 0.12f), white))
        assertAtLeast(4.5, DshnLight.contrastRatio(white, light.brandText))
        assertAtLeast(4.5, DshnLight.contrastRatio(dark.thinkText, darkSurface))
        assertAtLeast(4.5, DshnLight.contrastRatio(dark.thinkText, dark.think.copy(alpha = 0.09f), darkSurface))
        assertAtLeast(4.5, DshnLight.contrastRatio(dark.brandText, Color(0xFF7C93FF).copy(alpha = 0.12f), darkSurface))
        // Theme pairs reused for tinted labels (onWarningContainer / onErrorContainer).
        assertAtLeast(4.5, DshnLight.contrastRatio(Color(0xFF4A2A04), Color(0xFFFFF1D6)))
        assertAtLeast(4.5, DshnLight.contrastRatio(Color(0xFF7A1B1E), Color(0xFFFFE8E8)))
        assertAtLeast(4.5, DshnLight.contrastRatio(Color(0xFFFDE68A), Color(0xFF3A2A0A)))
        assertAtLeast(4.5, DshnLight.contrastRatio(Color(0xFFFFD6D7), Color(0xFF4A1C1F)))
    }

    private fun assertAtLeast(min: Double, actual: Double) {
        assertTrue("contrast $actual < $min", actual >= min)
    }
}

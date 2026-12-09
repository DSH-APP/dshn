package dev.dshn.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * What a status light says (UI standard §6). Light is only for things happening right now,
 * and only one light is lit on screen at a time. Every light also needs words next to it.
 */
enum class DshnLightState {
    /** Nothing happening: plain outline, no light. */
    Quiet,

    /** Agent is running a tool: blue-to-cyan sweep around the border. */
    Live,

    /** Model is reasoning: no border; the thinking block itself carries a violet shimmer. */
    Thinking,

    /** Needs the user's decision: amber ring breathing. */
    Waiting,

    /** Just finished: green outline that fades out after 900 ms. */
    Done,

    /** Failed or rejected: red outline, shakes once, never loops. */
    Failed
}

/**
 * Colours for status lights and the text that sits on tinted backgrounds.
 * Light colours are for light and graphics (3:1 is enough); the *Text colours reach 4.5:1 for small text.
 */
@Immutable
data class DshnLightPalette(
    /** Running sweep, head colour (brand blue). */
    val live: Color,
    /** Running sweep, tail colour (cyan). */
    val liveTail: Color,
    val think: Color,
    val thinkTail: Color,
    /** Violet for "thinking" text on a light violet tint. */
    val thinkText: Color,
    val wait: Color,
    val done: Color,
    val failed: Color,
    /** "Text blue": small blue text, and (from batch 2) the fill of primary buttons. */
    val brandText: Color,
    /** Glow strength: kept low on light backgrounds where a bright halo looks dirty. */
    val glowAlpha: Float
)

internal val LightThemeLights = DshnLightPalette(
    live = Color(0xFF4D6BFE),
    liveTail = Color(0xFF1BB8C9),
    think = Color(0xFF7A5AF8),
    thinkTail = Color(0xFF4D6BFE),
    thinkText = Color(0xFF5B3FD9),
    wait = Color(0xFFD97706),
    done = Color(0xFF16A34A),
    failed = Color(0xFFE5484D),
    brandText = Color(0xFF3D5AF1),
    glowAlpha = 0.38f
)

internal val DarkThemeLights = DshnLightPalette(
    live = Color(0xFF7C93FF),
    liveTail = Color(0xFF5ED9C6),
    think = Color(0xFFA48BFF),
    thinkTail = Color(0xFF7C93FF),
    thinkText = Color(0xFFC4B5FF),
    wait = Color(0xFFFBBF24),
    done = Color(0xFF4ADE80),
    failed = Color(0xFFFF6B6F),
    brandText = Color(0xFF7C93FF),
    glowAlpha = 0.62f
)

fun dshnLightPalette(dark: Boolean): DshnLightPalette = if (dark) DarkThemeLights else LightThemeLights

object DshnLight {
    /** Palette for the current theme; follows [LocalDshnColors]. */
    val colors: DshnLightPalette
        @Composable
        @ReadOnlyComposable
        get() = dshnLightPalette(LocalDshnColors.current.isDark)

    /** Context ring colour by fill fraction (0..1): [brand] below 80%, amber from 80%, red from 95%. */
    fun contextRingColor(fraction: Float, palette: DshnLightPalette, brand: Color): Color = when {
        fraction >= 0.95f -> palette.failed
        fraction >= 0.80f -> palette.wait
        else -> brand
    }

    /**
     * WCAG contrast ratio of [foreground] on [background]. Translucent colours are composited over
     * [backdrop] first (for tints such as a 9% violet wash on a white card).
     */
    fun contrastRatio(foreground: Color, background: Color, backdrop: Color = Color.White): Double {
        val bg = if (background.alpha < 1f) background.compositeOver(backdrop) else background
        val fg = if (foreground.alpha < 1f) foreground.compositeOver(bg) else foreground
        val l1 = fg.luminance().toDouble()
        val l2 = bg.luminance().toDouble()
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }
}

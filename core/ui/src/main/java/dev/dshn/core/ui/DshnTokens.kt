package dev.dshn.core.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Spacing on a 4dp grid (UI standard §4). The number is the multiple of 4dp: [X4] = 16dp.
 * Screen side margins are always [ScreenEdge].
 */
object DshnSpace {
    val X1 = 4.dp
    val X2 = 8.dp
    val X3 = 12.dp
    val X4 = 16.dp
    val X5 = 20.dp
    val X6 = 24.dp
    val X8 = 32.dp

    /** Left and right margin of every screen. */
    val ScreenEdge = 16.dp

    /** Smallest touch target. Visual size may be smaller, the touch area may not. */
    val TouchTarget = 48.dp
}

/**
 * Corner radii: five steps plus fully round (UI standard §4). Same values as the Material shapes in [DshnTheme].
 *
 * Stray radii fold into the steps: 6/9 → [XS], 10 → [S], 14 → [M], 18/20 → [L], 26 → [XL], 999 → full.
 * 1–2dp is only for progress bars and dividers and is not a corner step.
 */
object DshnRadius {
    /** Small tags, inline code. */
    val XS = 8.dp

    /** Input fields, code blocks, chips. */
    val S = 12.dp

    /** Cards, tool cards. */
    val M = 16.dp

    /** Bubbles, pop-up menus. */
    val L = 22.dp

    /** Bottom sheets, dialogs. */
    val XL = 28.dp
}

/** Ready-made shapes for [DshnRadius]; [Full] is for pills, buttons and dots. */
object DshnShape {
    val XS = RoundedCornerShape(DshnRadius.XS)
    val S = RoundedCornerShape(DshnRadius.S)
    val M = RoundedCornerShape(DshnRadius.M)
    val L = RoundedCornerShape(DshnRadius.L)
    val XL = RoundedCornerShape(DshnRadius.XL)
    val Full = CircleShape
}

/**
 * Text styles added next to the theme's eight (UI standard §3).
 * Numbers and code are monospace with tabular figures, so changing digits never shift the layout.
 */
object DshnType {
    /** Tags, counters, badges. */
    val LabelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)

    /** Commands, paths, tool output. */
    val CodeSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum"
    )

    /** Timers, percentages, progress counts. */
    val NumberMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum"
    )

    /** Compact monospace tabular numbers for tool timers, check latencies and exit codes. */
    val NumberSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    )
}

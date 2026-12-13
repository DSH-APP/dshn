package dev.dshn.core.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnLightState
import kotlinx.coroutines.delay
import android.graphics.Matrix as AndroidMatrix

/**
 * Press feedback (UI standard §5.5): shrinks to [pressedScale] in 100 ms while pressed, springs back (Snappy)
 * on release. Use 0.92 for buttons and [DshnMotion.PressScaleLarge] (0.98) for cards and whole rows.
 * Put it before `clickable(interactionSource = …)` so the whole target scales. Optional [haptic] fires on press.
 * Reduced motion: no scaling.
 */
fun Modifier.pressFeedback(
    interactionSource: InteractionSource,
    pressedScale: Float = DshnMotion.PressScale,
    haptic: DshnHaptic? = null
): Modifier = composed {
    val timing = currentMotionTiming()
    val pressed by interactionSource.collectIsPressedAsState()
    val view = LocalView.current
    val scale = remember { Animatable(1f) }
    // The haptic belongs to the press itself: keyed on `pressed` only, so switching reduce motion or slow motion
    // mid-press does not vibrate again.
    LaunchedEffect(pressed) {
        if (pressed && haptic != null) DshnHaptics.perform(view, haptic)
    }
    LaunchedEffect(pressed, timing) {
        when {
            timing.reduce -> scale.snapTo(1f)
            pressed -> scale.animateTo(pressedScale, timing.tween(DshnMotion.Micro, DshnMotion.Standard))
            else -> scale.animateTo(1f, timing.unitSpring(DshnMotion.Snappy))
        }
    }
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Glow rings drawn behind the content: extra width over the border and their share of the glow alpha. */
private val GlowExtraWidths = floatArrayOf(4f, 8f, 12f)
private val GlowShares = floatArrayOf(0.55f, 0.3f, 0.15f)

/**
 * Status light around a card (UI standard §6). Light only for what is happening now; one light per screen.
 *
 * - [DshnLightState.Live]: blue-to-cyan sweep, one lap per 2 beats, with a soft glow. After [calmAfterMillis]
 *   the glow fades and the lap slows to 4 beats.
 * - [DshnLightState.Waiting]: amber ring breathing every 2 beats, weak glow.
 * - [DshnLightState.Done]: green outline for 900 ms, then fades.
 * - [DshnLightState.Failed]: red outline (pair it with [shakeOnce]).
 * - [DshnLightState.Quiet] / [DshnLightState.Thinking]: nothing (thinking uses [shimmer] on the block itself).
 *
 * The sweep turns the colours, not the shape: one cached sweep shader whose local matrix is rotated per frame,
 * read in the draw phase only (no recomposition, no per-frame allocation). The glow is 3 widening, fading strokes
 * instead of blur, so it works on Android 11. When lit, the card should drop its own outline.
 *
 * [stateLabel] (e.g. "运行中") becomes the TalkBack state description; Waiting and Failed are announced.
 * Reduced motion: static outline in the state colour, no glow.
 */
fun Modifier.statusLight(
    state: DshnLightState,
    shape: Shape,
    strokeWidth: Dp = 1.5.dp,
    stateLabel: String? = null,
    calmAfterMillis: Long = DshnMotion.CalmAfterMillis
): Modifier = composed {
    val palette = DshnLight.colors
    val timing = currentMotionTiming()
    val angle = remember { mutableFloatStateOf(0f) }
    val breath = remember { mutableFloatStateOf(1f) }
    val glow = remember { Animatable(0f) }
    val doneAlpha = remember { Animatable(0f) }
    var calm by remember { mutableStateOf(false) }

    LaunchedEffect(state, timing, calmAfterMillis) {
        calm = false
        if (state == DshnLightState.Live && !timing.reduce) {
            delay(timing.work(calmAfterMillis))
            calm = true
        }
    }
    LaunchedEffect(state, calm, timing) {
        val target = when {
            timing.reduce -> 0f
            state == DshnLightState.Live -> if (calm) 0f else 1f
            state == DshnLightState.Waiting -> 0.5f
            else -> 0f
        }
        glow.animateTo(target, timing.tween(if (calm) DshnMotion.Long else DshnMotion.Medium))
    }
    HighFrameRateEffect(active = state == DshnLightState.Live || state == DshnLightState.Waiting)

    LaunchedEffect(state, calm, timing) {
        if (timing.reduce) {
            breath.floatValue = 1f
            return@LaunchedEffect
        }
        when (state) {
            DshnLightState.Live -> {
                val lap = timing.work(if (calm) DshnMotion.CalmCycle else DshnMotion.SweepCycle)
                var last = -1L
                loopFramesNanos { now ->
                    if (last >= 0L) {
                        angle.floatValue = MotionMath.advanceNanos(angle.floatValue / 360f, now - last, lap) * 360f
                    }
                    last = now
                }
            }
            DshnLightState.Waiting -> {
                val cycle = timing.work(DshnMotion.BreathCycle)
                loopFramesNanos { now -> breath.floatValue = MotionMath.breathLevelNanos(now, cycle) }
            }
            else -> breath.floatValue = 1f
        }
    }
    LaunchedEffect(state, timing) {
        if (state == DshnLightState.Done) {
            doneAlpha.snapTo(1f)
            delay(timing.work(DshnMotion.DoneFlash).toLong())
            val fade = if (timing.reduce) {
                tween<Float>(timing.reducedFade(), easing = LinearEasing)
            } else {
                timing.tween(DshnMotion.exitOf(DshnMotion.Medium), DshnMotion.Exit)
            }
            doneAlpha.animateTo(0f, fade)
        } else {
            doneAlpha.snapTo(0f)
        }
    }

    val semanticsModifier = if (stateLabel != null) {
        Modifier.semantics {
            stateDescription = stateLabel
            if (state == DshnLightState.Waiting || state == DshnLightState.Failed) liveRegion = LiveRegionMode.Polite
        }
    } else {
        Modifier
    }

    semanticsModifier.drawWithCache {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val outline = shape.createOutline(
            Size((size.width - strokePx).coerceAtLeast(0f), (size.height - strokePx).coerceAtLeast(0f)),
            layoutDirection,
            this
        )
        val path = Path().apply {
            addOutline(outline)
            translate(Offset(inset, inset))
        }
        val center = Offset(size.width / 2f, size.height / 2f)
        val faint = palette.live.copy(alpha = 0.22f)
        val sweepShader = SweepGradientShader(
            center = center,
            colors = listOf(faint, palette.live, palette.liveTail, faint, faint),
            colorStops = listOf(0f, 70f / 360f, 130f / 360f, 200f / 360f, 1f)
        )
        val sweepBrush = ShaderBrush(sweepShader)
        val matrix = AndroidMatrix()
        val border = Stroke(strokePx)
        val glowStrokes = GlowExtraWidths.map { Stroke(strokePx + it.dp.toPx()) }
        val waitGlow = Stroke(strokePx + 8.dp.toPx())

        onDrawWithContent {
            val g = glow.value
            if (state == DshnLightState.Live && !timing.reduce) {
                matrix.setRotate(angle.floatValue, center.x, center.y)
                sweepShader.setLocalMatrix(matrix)
            }
            if (g > 0.001f) {
                when (state) {
                    DshnLightState.Live -> glowStrokes.forEachIndexed { i, stroke ->
                        drawPath(path, sweepBrush, alpha = palette.glowAlpha * g * GlowShares[i], style = stroke)
                    }
                    DshnLightState.Waiting -> drawPath(
                        path,
                        palette.wait,
                        alpha = palette.glowAlpha * g * breath.floatValue,
                        style = waitGlow
                    )
                    else -> Unit
                }
            }
            drawContent()
            when (state) {
                DshnLightState.Live ->
                    if (timing.reduce) drawPath(path, palette.live, style = border)
                    else drawPath(path, sweepBrush, style = border)
                DshnLightState.Waiting -> drawPath(
                    path,
                    palette.wait,
                    alpha = if (timing.reduce) 1f else 0.3f + 0.65f * breath.floatValue,
                    style = border
                )
                DshnLightState.Done -> {
                    val a = doneAlpha.value
                    if (a > 0.001f) drawPath(path, palette.done, alpha = a, style = border)
                }
                DshnLightState.Failed -> drawPath(path, palette.failed, style = border)
                DshnLightState.Quiet, DshnLightState.Thinking -> Unit
            }
        }
    }
}

/**
 * Breathing opacity between [minAlpha] and [maxAlpha], one breath per 2 beats, in phase with every other
 * breathing element. Reduced motion: holds at [maxAlpha]. [enabled] = false leaves the content untouched.
 */
fun Modifier.breathing(
    enabled: Boolean = true,
    minAlpha: Float = 0.3f,
    maxAlpha: Float = 0.95f
): Modifier = composed {
    val timing = currentMotionTiming()
    val level = remember { mutableFloatStateOf(1f) }
    HighFrameRateEffect(active = enabled)
    LaunchedEffect(enabled, timing) {
        if (!enabled || timing.reduce) {
            level.floatValue = 1f
            return@LaunchedEffect
        }
        val cycle = timing.work(DshnMotion.BreathCycle)
        loopFramesNanos { now -> level.floatValue = MotionMath.breathLevelNanos(now, cycle) }
    }
    graphicsLayer {
        alpha = if (enabled) minAlpha + (maxAlpha - minAlpha) * level.floatValue else 1f
    }
}

/**
 * Shimmer band sweeping across the content's own pixels (text glyphs, skeleton bars), one sweep per 1.33 beats;
 * after [calmAfterMillis] it slows to one sweep per 4 beats. [color] defaults to the theme's thinking tail colour.
 * Reduced motion: no band, the content stays as it is.
 */
fun Modifier.shimmer(
    enabled: Boolean = true,
    color: Color = Color.Unspecified,
    calmAfterMillis: Long = DshnMotion.CalmAfterMillis
): Modifier = composed {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val bandColor = if (color == Color.Unspecified) palette.thinkTail.copy(alpha = 0.6f) else color
    val active = enabled && !timing.reduce
    val progress = remember { mutableFloatStateOf(0f) }
    var calm by remember { mutableStateOf(false) }

    LaunchedEffect(active, timing, calmAfterMillis) {
        calm = false
        if (active) {
            delay(timing.work(calmAfterMillis))
            calm = true
        }
    }
    HighFrameRateEffect(active = active)
    LaunchedEffect(active, calm, timing) {
        if (!active) return@LaunchedEffect
        val cycle = timing.work(if (calm) DshnMotion.CalmCycle else DshnMotion.ShimmerCycle)
        var last = -1L
        loopFramesNanos { now ->
            if (last >= 0L) progress.floatValue = MotionMath.advanceNanos(progress.floatValue, now - last, cycle)
            last = now
        }
    }

    graphicsLayer {
        compositingStrategy = if (active) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithCache {
        val bandWidth = size.width * 0.6f
        val shader = LinearGradientShader(
            from = Offset.Zero,
            to = Offset(bandWidth, 0f),
            colors = listOf(Color.Transparent, bandColor, Color.Transparent)
        )
        val brush = ShaderBrush(shader)
        val matrix = AndroidMatrix()
        onDrawWithContent {
            drawContent()
            if (active) {
                val x = -bandWidth + (size.width + bandWidth) * progress.floatValue
                matrix.setTranslate(x, 0f)
                shader.setLocalMatrix(matrix)
                drawRect(brush, blendMode = BlendMode.SrcAtop)
            }
        }
    }
}

/**
 * Shakes sideways once (≈420 ms) whenever [trigger] changes to a new non-null value, never on first show.
 * Pair failures with [DshnHaptic.Reject]. Reduced motion: no shake (the red colour carries the meaning).
 */
fun Modifier.shakeOnce(trigger: Any?, amplitude: Dp = 6.dp): Modifier = composed {
    val timing = currentMotionTiming()
    val progress = remember { Animatable(1f) }
    val lastTrigger = remember { mutableStateOf(trigger) }
    LaunchedEffect(trigger) {
        if (trigger == lastTrigger.value) return@LaunchedEffect
        lastTrigger.value = trigger
        if (trigger == null || timing.reduce) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, tween(timing.anim(DshnMotion.Shake), easing = LinearEasing))
    }
    // Reduce motion switched on mid-shake: settle at rest at once. Not done by keying the effect above on timing,
    // because its replay guard would then return early and leave the card frozen off-centre.
    LaunchedEffect(timing.reduce) {
        if (timing.reduce) progress.snapTo(1f)
    }
    graphicsLayer {
        translationX = MotionMath.shakeOffset(progress.value) * amplitude.toPx()
    }
}

/**
 * New content rises 14dp while fading in (260 ms, enter curve), staggered by [index] (30 ms steps, first 6 items).
 * In lazy lists enable it only for items that are really new, not ones scrolled back into view.
 * Reduced motion: a 120 ms fade without movement.
 */
fun Modifier.riseIn(index: Int = 0, enabled: Boolean = true): Modifier = composed {
    val timing = currentMotionTiming()
    val progress = remember { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value >= 1f) return@LaunchedEffect
        if (timing.reduce) {
            progress.animateTo(1f, tween(timing.reducedFade(), easing = LinearEasing))
        } else {
            delay(timing.staggerDelay(index).toLong())
            progress.animateTo(1f, timing.tween(DshnMotion.Medium, DshnMotion.Enter))
        }
    }
    graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = if (timing.reduce) 0f else (1f - p) * DshnMotion.RiseOffsetDp.dp.toPx()
    }
}

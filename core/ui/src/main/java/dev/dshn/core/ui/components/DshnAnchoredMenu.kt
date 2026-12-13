package dev.dshn.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import kotlinx.coroutines.delay

/**
 * Anchor-origin entrance container for popups and dropdown menus (UI standard §1.3, §5.5, §9.4 P1).
 *
 * Scales gently from [pivotX]/[pivotY] with the Bouncy spring (0.90 → 1.0) while fading in over
 * [DshnMotion.Short], all read in `graphicsLayer` so there is zero per-frame recomposition.
 * Under reduced motion, uses a 120 ms opacity fade without scaling.
 */
@Composable
fun DshnAnchoredMenuReveal(
    modifier: Modifier = Modifier,
    pivotX: Float = 0.5f,
    pivotY: Float = 0f,
    content: @Composable () -> Unit
) {
    val timing = currentMotionTiming()
    val scale = remember { Animatable(if (timing.reduce) 1f else 0.90f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (timing.reduce) {
            scale.snapTo(1f)
            alpha.animateTo(1f, tween(timing.reducedFade(), easing = LinearEasing))
        } else {
            scale.animateTo(1f, timing.unitSpring(DshnMotion.Bouncy))
        }
    }
    LaunchedEffect(Unit) {
        if (!timing.reduce) {
            alpha.animateTo(1f, timing.tween(DshnMotion.Short, DshnMotion.Enter))
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            transformOrigin = TransformOrigin(pivotX, pivotY)
            val s = scale.value
            scaleX = s
            scaleY = s
            this.alpha = alpha.value
        }
    ) {
        content()
    }
}

/**
 * Staggered entrance for individual dropdown/menu items (30 ms per item, capped at 6 items, §5.4).
 * Translates slightly from [fromBottom] direction while fading in; instant fade under reduced motion.
 */
@Composable
fun DshnStaggeredMenuItem(
    index: Int,
    modifier: Modifier = Modifier,
    fromBottom: Boolean = false,
    content: @Composable () -> Unit
) {
    val timing = currentMotionTiming()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (timing.reduce) {
            progress.animateTo(1f, tween(timing.reducedFade(), easing = LinearEasing))
        } else {
            delay(timing.staggerDelay(index).toLong())
            progress.animateTo(1f, timing.tween(DshnMotion.Short, DshnMotion.Enter))
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p
            translationY = if (timing.reduce) {
                0f
            } else {
                val shift = (1f - p) * 8.dp.toPx()
                if (fromBottom) shift else -shift
            }
        }
    ) {
        content()
    }
}

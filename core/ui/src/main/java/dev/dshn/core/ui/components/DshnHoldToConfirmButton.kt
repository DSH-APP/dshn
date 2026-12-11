package dev.dshn.core.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import dev.dshn.core.ui.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Tracks Android's TalkBack / touch-exploration state live so [DshnHoldToConfirmButton] immediately
 * switches its visible label to "Tap twice to approve" when TalkBack is active (UI standard §8).
 */
@Composable
fun rememberTouchExplorationEnabled(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    var enabled by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        if (manager == null) return@DisposableEffect onDispose {}
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { active ->
            enabled = active
        }
        manager.addTouchExplorationStateChangeListener(listener)
        enabled = manager.isTouchExplorationEnabled
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

/**
 * Safety-first approval button for high-risk actions (UI standard §1.4, §5.3, §7, §8, §9.4).
 *
 * - **Touch path**: press and hold linearly for 900 ms (`timing.work`, never shortened by reduced motion).
 *   Ticks (`SEGMENT_TICK` / `CLOCK_TICK`) at 1/3 and 2/3 progress; releasing early springs back to 0 with
 *   the Gentle spring without approving. Reaching 100% fires `CONFIRM` haptic and [onConfirmed].
 * - **Assistive / keyboard path** (TalkBack, Switch Access, Voice Access, hardware keyboard):
 *   a click/Enter arms the button at 50% fill ("Tap again to approve (3s)"); a second click within
 *   3 000 ms approves, while timeout disarms cleanly back to 0.
 */
@Composable
fun DshnHoldToConfirmButton(
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String = tr("批准此高风险操作", "Approve this high-risk action"),
    idleLabel: String = tr("按住批准", "Hold to approve"),
    assistiveIdleLabel: String = tr("点两次批准", "Tap twice to approve"),
    armedLabel: String = tr("再点一次批准（3 秒内）", "Tap again to approve (3s)"),
    approvedLabel: String = tr("已批准", "Approved"),
    enabled: Boolean = true,
    forceAssistiveMode: Boolean = false
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val latestOnConfirmed by rememberUpdatedState(onConfirmed)
    val touchExploration = rememberTouchExplorationEnabled() || forceAssistiveMode

    val fillProgress = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    var holdJob by remember { mutableStateOf<Job?>(null) }
    var armTimerJob by remember { mutableStateOf<Job?>(null) }

    HighFrameRateEffect(active = enabled && !confirmed && (holding || !armed))
    val hintBreath = remember { mutableFloatStateOf(0.5f) }
    LaunchedEffect(enabled, confirmed, holding, armed, timing) {
        if (!enabled || confirmed || holding || armed || timing.reduce) {
            hintBreath.floatValue = 1f
            return@LaunchedEffect
        }
        val cycle = timing.work(DshnMotion.BreathCycle)
        loopFramesNanos { now -> hintBreath.floatValue = MotionMath.breathLevelNanos(now, cycle) }
    }

    fun finishConfirm() {
        if (confirmed) return
        confirmed = true
        armed = false
        holding = false
        armTimerJob?.cancel()
        armTimerJob = null
        holdJob?.cancel()
        holdJob = null
        DshnHaptics.confirm(view)
        scope.launch {
            fillProgress.snapTo(1f)
            delay(timing.work(220).toLong())
            latestOnConfirmed()
        }
    }

    fun disarmAssistive() {
        armTimerJob?.cancel()
        armTimerJob = null
        armed = false
        scope.launch {
            fillProgress.animateTo(0f, timing.unitSpring(DshnMotion.Gentle))
        }
    }

    fun handleAssistiveTap() {
        if (!enabled || confirmed) return
        if (!armed) {
            armed = true
            scope.launch {
                fillProgress.animateTo(0.5f, timing.tween(DshnMotion.Short))
            }
            armTimerJob?.cancel()
            armTimerJob = scope.launch {
                delay(timing.work(DshnMotion.TwoStepWindow).toLong())
                if (armed && !confirmed) disarmAssistive()
            }
        } else {
            finishConfirm()
        }
    }

    fun startHold() {
        if (!enabled || confirmed) return
        holding = true
        holdJob?.cancel()
        holdJob = scope.launch {
            val durationMs = timing.work(DshnMotion.HoldToConfirm).coerceAtLeast(1)
            val startNanos = withFrameNanos { it }
            var ticksFired = 0
            while (true) {
                val elapsedMs = (withFrameNanos { it } - startNanos) / 1_000_000.0
                val p = (elapsedMs / durationMs).toFloat().coerceIn(0f, 1f)
                fillProgress.snapTo(p)
                val nextTick = (p * 3f).toInt()
                if (nextTick > ticksFired && p < 1f) {
                    ticksFired = nextTick
                    DshnHaptics.tick(view)
                }
                if (p >= 1f) {
                    finishConfirm()
                    return@launch
                }
            }
        }
    }

    fun cancelHold() {
        if (!holding || confirmed) return
        holding = false
        holdJob?.cancel()
        holdJob = null
        scope.launch {
            fillProgress.animateTo(0f, timing.unitSpring(DshnMotion.Gentle))
        }
    }

    val visibleLabel = when {
        confirmed -> approvedLabel
        armed -> armedLabel
        touchExploration -> assistiveIdleLabel
        else -> idleLabel
    }

    val touchModifier = if (touchExploration) {
        Modifier.clickable(enabled = enabled && !confirmed) { handleAssistiveTap() }
    } else {
        Modifier.pointerInput(enabled, confirmed, timing) {
            if (!enabled || confirmed) return@pointerInput
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                startHold()
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active == null) {
                            cancelHold()
                            break
                        }
                        val pos = active.position
                        val slop = 24.dp.toPx()
                        val inside = pos.x >= -slop && pos.x <= size.width + slop &&
                            pos.y >= -slop && pos.y <= size.height + slop
                        if (!inside) {
                            cancelHold()
                            break
                        }
                    }
                } catch (_: Throwable) {
                    cancelHold()
                }
            }
        }
    }

    val containerBg = if (enabled) cs.onSurface else cs.surfaceVariant
    val textColor = if (enabled) cs.background else cs.outline
    val fillColor = palette.failed

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DshnSpace.TouchTarget)
            .drawBehind {
                if (!enabled || confirmed) return@drawBehind
                val haloAlpha = when {
                    armed -> 0.35f
                    holding -> 0f
                    timing.reduce -> 0.25f
                    else -> 0.24f * hintBreath.floatValue
                }
                if (haloAlpha > 0.001f) {
                    val spread = if (armed || timing.reduce) 3.dp.toPx() else (5.dp.toPx() * hintBreath.floatValue)
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(-spread, -spread),
                        size = Size(size.width + spread * 2f, size.height + spread * 2f),
                        cornerRadius = CornerRadius(size.height / 2f + spread, size.height / 2f + spread),
                        alpha = haloAlpha
                    )
                }
            }
            .clip(DshnShape.Full)
            .background(containerBg)
            .then(
                if (armed) Modifier.border(2.dp, fillColor, DshnShape.Full) else Modifier
            )
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyUp &&
                    (keyEvent.key == Key.Enter || keyEvent.key == Key.Spacebar || keyEvent.key == Key.DirectionCenter)
                ) {
                    handleAssistiveTap()
                    true
                } else {
                    false
                }
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = visibleLabel
                if (armed || confirmed) liveRegion = LiveRegionMode.Polite
                onClick(label = actionLabel) {
                    handleAssistiveTap()
                    true
                }
            }
            .then(touchModifier),
        contentAlignment = Alignment.Center
    ) {
        // Progress fill grows left-to-right in graphicsLayer (zero recomposition per frame).
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = fillProgress.value
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .background(fillColor)
        )

        Row(
            modifier = Modifier.padding(horizontal = DshnSpace.X4, vertical = DshnSpace.X3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (confirmed) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = cs.onError,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = visibleLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (confirmed) cs.onError else textColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.shakeOnce
import kotlinx.coroutines.delay

/** Feedback state of [DshnPairingCodeField] (UI standard §9.4 P2). */
enum class PairingCodeState {
    Normal,
    Success,
    Error
}

/** Pure sanitizer keeping only ASCII digits up to [maxLength]. Unit-tested on JVM. */
fun sanitizePairingCodeInput(raw: String, maxLength: Int = 6): String =
    raw.filter { it in '0'..'9' }.take(maxLength.coerceAtLeast(1))

/**
 * 6-digit wireless ADB pairing code input (UI standard §5.4, §9.4 P2, prototype `gOtp`).
 *
 * - Each filled digit pops in with [DshnMotion.Bouncy]; the next empty slot highlights with brand blue.
 * - [PairingCodeState.Success]: fires a green wave across all 6 cells staggered by
 *   [DshnMotion.SuccessWaveStep] (40 ms) + [DshnHaptics.confirm].
 * - [PairingCodeState.Error]: turns all 6 cells red, shakes once ([shakeOnce]), and triggers
 *   [DshnHaptics.reject].
 * - Uses a real [BasicTextField] so numeric IME, paste, and backspace work natively.
 */
@Composable
fun DshnPairingCodeField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 6,
    state: PairingCodeState = PairingCodeState.Normal,
    enabled: Boolean = true
) {
    val timing = currentMotionTiming()
    val view = LocalView.current
    val cleaned = sanitizePairingCodeInput(value, length)

    var errorShakeNonce by remember { mutableIntStateOf(0) }
    var lastState by remember { mutableIntStateOf(state.ordinal) }
    LaunchedEffect(state) {
        if (state.ordinal != lastState) {
            when (state) {
                PairingCodeState.Success -> DshnHaptics.confirm(view)
                PairingCodeState.Error -> {
                    errorShakeNonce++
                    DshnHaptics.reject(view)
                }
                PairingCodeState.Normal -> Unit
            }
            lastState = state.ordinal
        }
    }

    BasicTextField(
        value = cleaned,
        onValueChange = { onValueChange(sanitizePairingCodeInput(it, length)) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        cursorBrush = SolidColor(DshnLight.colors.live),
        modifier = modifier
            .fillMaxWidth()
            .shakeOnce(trigger = errorShakeNonce.takeIf { it > 0 }),
        decorationBox = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (i in 0 until length) {
                    val ch = cleaned.getOrNull(i)
                    val isCurrent = enabled && state == PairingCodeState.Normal && i == cleaned.length
                    PairingDigitCell(
                        char = ch,
                        index = i,
                        isCurrent = isCurrent,
                        state = state,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    )
}

@Composable
private fun PairingDigitCell(
    char: Char?,
    index: Int,
    isCurrent: Boolean,
    state: PairingCodeState,
    modifier: Modifier = Modifier
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme

    val waveOffset = remember { Animatable(0f) }
    LaunchedEffect(state, timing) {
        if (state == PairingCodeState.Success && !timing.reduce) {
            delay(timing.anim(index * DshnMotion.SuccessWaveStep).toLong())
            waveOffset.animateTo(-6f, timing.tween(DshnMotion.Short, DshnMotion.Enter))
            waveOffset.animateTo(0f, timing.spring(DshnMotion.Bouncy, visibilityThreshold = 0.05f))
        } else {
            waveOffset.snapTo(0f)
        }
    }

    val digitScale by animateFloatAsState(
        targetValue = if (char != null || timing.reduce) 1f else 0.55f,
        animationSpec = timing.unitSpring(DshnMotion.Bouncy),
        label = "otpDigitScale$index"
    )
    val digitAlpha by animateFloatAsState(
        targetValue = if (char != null) 1f else 0f,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "otpDigitAlpha$index"
    )

    val borderColor by animateColorAsState(
        targetValue = when {
            state == PairingCodeState.Success -> palette.done
            state == PairingCodeState.Error -> cs.error
            isCurrent -> palette.live
            char != null -> cs.outline
            else -> semantic.cardBorder
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "otpBorder$index"
    )
    val containerColor by animateColorAsState(
        targetValue = when {
            state == PairingCodeState.Success -> semantic.successContainer
            state == PairingCodeState.Error -> cs.errorContainer
            isCurrent -> cs.primaryContainer.copy(alpha = 0.35f)
            else -> semantic.subtleBg
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "otpBg$index"
    )
    val textColor = when (state) {
        PairingCodeState.Success -> semantic.onSuccessContainer
        PairingCodeState.Error -> cs.onErrorContainer
        PairingCodeState.Normal -> cs.onSurface
    }

    Surface(
        shape = DshnShape.S,
        color = containerColor,
        border = BorderStroke(if (isCurrent || state != PairingCodeState.Normal) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .heightIn(min = DshnSpace.TouchTarget)
            .graphicsLayer {
                translationY = waveOffset.value.dp.toPx()
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = char?.toString() ?: "",
                style = DshnType.NumberMedium.copy(fontWeight = FontWeight.Bold),
                color = textColor,
                maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    scaleX = digitScale
                    scaleY = digitScale
                    alpha = digitAlpha
                }
            )
        }
    }
}

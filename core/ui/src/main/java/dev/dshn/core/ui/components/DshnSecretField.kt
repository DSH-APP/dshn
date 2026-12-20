package dev.dshn.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.motion.shakeOnce
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay

/** Per-character stagger delay (ms) for secret reveal/hide flip (prototype §9.4 P1). */
internal const val SECRET_FLIP_STAGGER_MS = 8
internal const val SECRET_FLIP_HALF_MS = 90
internal const val SECRET_FLIP_MAX_CHARS = 24

/** Pure timing helper computing the flip start delay for character [index]. Unit-tested on JVM. */
internal fun secretFlipDelayMillis(index: Int): Int =
    index.coerceIn(0, SECRET_FLIP_MAX_CHARS - 1) * SECRET_FLIP_STAGGER_MS

/** Pure helper computing total duration (ms) for a character-flip cascade over [length] characters. */
internal fun secretFlipTotalDurationMillis(length: Int): Int {
    val count = length.coerceIn(0, SECRET_FLIP_MAX_CHARS)
    if (count == 0) return 0
    return (count - 1) * SECRET_FLIP_STAGGER_MS + SECRET_FLIP_HALF_MS * 2
}

/**
 * Editable secret / API key text field with per-character 8 ms staggered flip transition when
 * toggling visibility, tactile eye icon morph, and single-shake error feedback (UI standard §9.4 P1).
 *
 * Keeps the native [OutlinedTextField] underneath at all times so IME, paste, cursor movement, and
 * selection work reliably; during the brief flip cascade (~250–380 ms) a visual glyph strip animates
 * in `graphicsLayer` (`rotationX` + `alpha`) and cleanly hands control right back.
 */
@Composable
fun DshnSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = "API Key",
    placeholder: String = "sk-…",
    containerColor: Color? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    errorShakeTrigger: Any? = null,
    inputTestTag: String? = null
) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val timing = currentMotionTiming()
    var revealed by remember { mutableStateOf(false) }
    var flipNonce by remember { mutableIntStateOf(0) }
    var flipping by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(flipNonce) {
        if (flipNonce == 0) return@LaunchedEffect
        if (timing.reduce || value.isEmpty()) {
            flipping = false
            return@LaunchedEffect
        }
        flipping = true
        val total = timing.anim(secretFlipTotalDurationMillis(value.length))
        delay(total.toLong() + 24L)
        flipping = false
    }

    val textColor = cs.onSurface
    val hiddenDuringFlip = flipping && !timing.reduce && value.isNotEmpty()
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> cs.error
            focused -> cs.primary
            else -> semantic.cardBorder
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "secretFieldBorder"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shakeOnce(trigger = errorShakeTrigger),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (isError) cs.error else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Surface(
            shape = DshnShape.S,
            color = containerColor ?: semantic.subtleBg,
            border = BorderStroke(if (focused || isError) 1.25.dp else 1.dp, borderColor),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .padding(start = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = value,
                        onValueChange = {
                            flipping = false
                            onValueChange(it)
                        },
                        singleLine = true,
                        visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            color = if (hiddenDuringFlip) textColor.copy(alpha = 0f) else textColor
                        ),
                        cursorBrush = SolidColor(if (isError) cs.error else cs.primary),
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp)
                            .onFocusChanged { focused = it.isFocused }
                            .then(if (inputTestTag != null) Modifier.testTag(inputTestTag) else Modifier),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (value.isEmpty() && placeholder.isNotEmpty()) {
                                    Text(
                                        text = placeholder,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                        color = cs.outline,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                inner()
                            }
                        }
                    )
                    SecretEyeToggleButton(
                        revealed = revealed,
                        onToggle = {
                            revealed = !revealed
                            flipNonce++
                        }
                    )
                }

                if (hiddenDuringFlip) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 12.dp, end = 52.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SecretFlipGlyphStrip(
                            value = value,
                            revealed = revealed,
                            flipNonce = flipNonce,
                            startFromOpposite = true
                        )
                    }
                }
            }
        }
        if (supportingText != null) {
            Box(Modifier.padding(horizontal = 2.dp)) {
                supportingText()
            }
        }
    }
}

/**
 * Read-only secret preview card with 8 ms staggered per-character flip (used for masked keys & catalog).
 */
@Composable
fun DshnSecretFlipPreview(
    value: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    errorShakeTrigger: Any? = null
) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    var revealed by remember { mutableStateOf(false) }
    var flipNonce by remember { mutableIntStateOf(0) }

    Surface(
        shape = DshnShape.S,
        color = semantic.subtleBg,
        border = BorderStroke(if (isError) 1.5.dp else 1.dp, if (isError) cs.error else semantic.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DshnSpace.TouchTarget)
            .shakeOnce(trigger = errorShakeTrigger)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = DshnSpace.X3, end = DshnSpace.X1, top = DshnSpace.X1, bottom = DshnSpace.X1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                SecretFlipGlyphStrip(
                    value = value,
                    revealed = revealed,
                    flipNonce = flipNonce
                )
            }
            SecretEyeToggleButton(
                revealed = revealed,
                onToggle = {
                    revealed = !revealed
                    flipNonce++
                }
            )
        }
    }
}

@Composable
private fun SecretEyeToggleButton(
    revealed: Boolean,
    onToggle: () -> Unit
) {
    val timing = currentMotionTiming()
    val interactionSource = remember { MutableInteractionSource() }
    val showAlpha by animateFloatAsState(
        targetValue = if (revealed) 0f else 1f,
        animationSpec = if (timing.reduce) tween(timing.reducedFade()) else timing.tween(DshnMotion.Short),
        label = "eyeShowAlpha"
    )
    val hideAlpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = if (timing.reduce) tween(timing.reducedFade()) else timing.tween(DshnMotion.Short),
        label = "eyeHideAlpha"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (revealed || timing.reduce) 1f else 0.94f,
        animationSpec = timing.unitSpring(DshnMotion.Bouncy),
        label = "eyeScale"
    )

    IconButton(
        onClick = onToggle,
        interactionSource = interactionSource,
        modifier = Modifier
            .size(DshnSpace.TouchTarget)
            .pressFeedback(interactionSource = interactionSource, pressedScale = DshnMotion.PressScale)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Visibility,
                contentDescription = if (revealed) null else tr("显示", "Show"),
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        alpha = showAlpha
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
            Icon(
                imageVector = Icons.Rounded.VisibilityOff,
                contentDescription = if (revealed) tr("隐藏", "Hide") else null,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        alpha = hideAlpha
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
        }
    }
}

@Composable
private fun SecretFlipGlyphStrip(
    value: String,
    revealed: Boolean,
    flipNonce: Int,
    startFromOpposite: Boolean = false
) {
    val clipped = value.take(SECRET_FLIP_MAX_CHARS)
    val truncated = value.length > SECRET_FLIP_MAX_CHARS
    Row(verticalAlignment = Alignment.CenterVertically) {
        clipped.forEachIndexed { index, ch ->
            SecretFlipChar(
                char = ch,
                index = index,
                revealed = revealed,
                flipNonce = flipNonce,
                startFromOpposite = startFromOpposite
            )
        }
        if (truncated) {
            Text(
                text = "…",
                style = DshnType.NumberMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Clip
            )
        }
    }
}

@Composable
private fun SecretFlipChar(
    char: Char,
    index: Int,
    revealed: Boolean,
    flipNonce: Int,
    startFromOpposite: Boolean
) {
    val timing = currentMotionTiming()
    val density = LocalDensity.current.density
    var shownChar by remember {
        val initialRevealed = if (startFromOpposite) !revealed else revealed
        mutableStateOf(if (initialRevealed) char else '•')
    }
    val flipAngle = remember { Animatable(0f) }

    LaunchedEffect(flipNonce, revealed, char) {
        val targetChar = if (revealed) char else '•'
        if (flipNonce == 0 || timing.reduce) {
            shownChar = targetChar
            flipAngle.snapTo(0f)
            return@LaunchedEffect
        }
        delay(timing.anim(secretFlipDelayMillis(index)).toLong())
        val half = timing.anim(SECRET_FLIP_HALF_MS)
        flipAngle.animateTo(90f, tween(half, easing = DshnMotion.Exit))
        shownChar = targetChar
        flipAngle.snapTo(-90f)
        flipAngle.animateTo(0f, tween(half, easing = DshnMotion.Enter))
    }

    Text(
        text = shownChar.toString(),
        style = DshnType.NumberMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.graphicsLayer {
            val angle = flipAngle.value
            rotationX = angle
            cameraDistance = 12f * density
            alpha = (1f - kotlin.math.abs(angle) / 115f).coerceIn(0.15f, 1f)
        }
    )
}

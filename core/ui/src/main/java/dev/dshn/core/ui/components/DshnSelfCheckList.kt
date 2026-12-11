package dev.dshn.core.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.HighFrameRateEffect
import dev.dshn.core.ui.motion.MotionMath
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.loopFramesNanos
import dev.dshn.core.ui.motion.shakeOnce
import dev.dshn.core.ui.tr

/** Status of one check row in [DshnSelfCheckList] (UI standard §9.4 P1). */
enum class SelfCheckStatus {
    Idle,
    Running,
    Passed,
    Warn,
    Failed,
    Skipped
}

/** UI model for a single environment or self-test check item. */
data class DshnSelfCheckItem(
    val id: String,
    val title: String,
    val detail: String = "",
    val status: SelfCheckStatus = SelfCheckStatus.Idle,
    val metricText: String? = null,
    val exitCode: Int? = null
)

private val EXIT_CODE_REGEX = Regex("""(?i)\bexit(?:[_\s]*code)?\s*[=:]\s*(-?\d+)\b""")

/**
 * Pure helper extracting a process exit code (e.g. `exit=159`) from check detail text so failures
 * surface an explicit monospace badge (UI standard §9.4 P1). Unit-tested on JVM.
 */
fun extractSelfCheckExitCode(detail: String): Int? =
    EXIT_CODE_REGEX.find(detail)?.groupValues?.getOrNull(1)?.toIntOrNull()

/**
 * Animated sequential self-check list (UI standard §9.4 P1, prototype `gChecks`).
 *
 * - [SelfCheckStatus.Running]: 0.75-beat smooth arc spinner on the nanosecond clock.
 * - [SelfCheckStatus.Passed]: green checkmark pops in with [DshnMotion.Bouncy].
 * - [SelfCheckStatus.Failed]: row shakes once ([shakeOnce]), triggers [DshnHaptics.reject],
 *   and highlights the exit code (`exit=159`) in a WCAG-compliant monospace badge.
 * - [SelfCheckStatus.Skipped]: muted row labeled "跳过" / "Skipped", never spins.
 */
@Composable
fun DshnSelfCheckList(
    items: List<DshnSelfCheckItem>,
    modifier: Modifier = Modifier,
    multilineDetail: Boolean = false,
    hapticOnFailure: Boolean = true
) {
    Column(modifier = modifier.fillMaxWidth()) {
        items.forEachIndexed { index, item ->
            if (index > 0) SettingsDivider(indent = 52.dp)
            DshnSelfCheckRow(
                item = item,
                multilineDetail = multilineDetail,
                hapticOnFailure = hapticOnFailure
            )
        }
    }
}

@Composable
fun DshnSelfCheckRow(
    item: DshnSelfCheckItem,
    modifier: Modifier = Modifier,
    multilineDetail: Boolean = false,
    hapticOnFailure: Boolean = true
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current

    var failShakeNonce by remember(item.id) { mutableIntStateOf(0) }
    var lastStatus by remember(item.id) { mutableIntStateOf(item.status.ordinal) }
    LaunchedEffect(item.status) {
        if (item.status == SelfCheckStatus.Failed && lastStatus != SelfCheckStatus.Failed.ordinal) {
            failShakeNonce++
            if (hapticOnFailure) DshnHaptics.reject(view)
        }
        lastStatus = item.status.ordinal
    }

    val resolvedExitCode = item.exitCode ?: if (item.status == SelfCheckStatus.Failed) {
        extractSelfCheckExitCode(item.detail)
    } else {
        null
    }
    val stackDetail = multilineDetail || item.detail.length > 26 || item.detail.contains('\n')
    val stateLabel = when (item.status) {
        SelfCheckStatus.Idle -> tr("等待中", "Pending")
        SelfCheckStatus.Running -> tr("检测中", "Checking")
        SelfCheckStatus.Passed -> tr("通过", "Passed")
        SelfCheckStatus.Warn -> tr("警告", "Warning")
        SelfCheckStatus.Failed -> if (resolvedExitCode != null) tr("失败，退出码 $resolvedExitCode", "Failed, exit $resolvedExitCode") else tr("失败", "Failed")
        SelfCheckStatus.Skipped -> tr("跳过", "Skipped")
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shakeOnce(trigger = failShakeNonce.takeIf { it > 0 })
            .semantics {
                stateDescription = stateLabel
                if (item.status == SelfCheckStatus.Failed) liveRegion = LiveRegionMode.Polite
            }
            .alpha(if (item.status == SelfCheckStatus.Skipped) 0.58f else 1f)
            .padding(horizontal = DshnSpace.X4, vertical = DshnSpace.X3),
        verticalAlignment = if (stackDetail) Alignment.Top else Alignment.CenterVertically
    ) {
        SelfCheckGlyph(
            status = item.status,
            modifier = Modifier
                .padding(top = if (stackDetail) 2.dp else 0.dp)
                .size(22.dp)
        )
        Spacer(Modifier.width(DshnSpace.X3))
        if (stackDetail) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DshnSpace.X1)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (item.status == SelfCheckStatus.Failed) cs.error else cs.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    SelfCheckTrailingBadge(
                        status = item.status,
                        metricText = item.metricText,
                        exitCode = resolvedExitCode
                    )
                }
                if (item.detail.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = item.detail,
                            style = if (item.status == SelfCheckStatus.Failed) DshnType.CodeSmall else MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (item.status == SelfCheckStatus.Failed) cs.error else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(DshnSpace.X2))
            if (resolvedExitCode != null || item.metricText != null || item.status == SelfCheckStatus.Skipped) {
                SelfCheckTrailingBadge(
                    status = item.status,
                    metricText = item.metricText ?: item.detail.takeIf { it.isNotBlank() },
                    exitCode = resolvedExitCode
                )
            } else if (item.detail.isNotBlank()) {
                Text(
                    text = item.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SelfCheckTrailingBadge(
    status: SelfCheckStatus,
    metricText: String?,
    exitCode: Int?
) {
    val cs = MaterialTheme.colorScheme
    when {
        exitCode != null -> {
            Surface(
                shape = DshnShape.XS,
                color = cs.errorContainer
            ) {
                Text(
                    text = "exit=$exitCode",
                    style = DshnType.NumberSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onErrorContainer,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        status == SelfCheckStatus.Skipped -> {
            Text(
                text = tr("跳过", "Skipped"),
                style = DshnType.LabelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1
            )
        }
        !metricText.isNullOrBlank() -> {
            Text(
                text = metricText,
                style = DshnType.NumberSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SelfCheckGlyph(
    status: SelfCheckStatus,
    modifier: Modifier = Modifier
) {
    val timing = currentMotionTiming()
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme

    val spinAngle = remember { mutableFloatStateOf(0f) }
    HighFrameRateEffect(active = status == SelfCheckStatus.Running)
    LaunchedEffect(status, timing) {
        if (status != SelfCheckStatus.Running || timing.reduce) return@LaunchedEffect
        val cycle = timing.work(DshnMotion.SpinnerCycle)
        var last = -1L
        loopFramesNanos { now ->
            if (last >= 0L) {
                spinAngle.floatValue = MotionMath.advanceNanos(spinAngle.floatValue / 360f, now - last, cycle) * 360f
            }
            last = now
        }
    }

    val iconScale by animateFloatAsState(
        targetValue = if (status == SelfCheckStatus.Passed || status == SelfCheckStatus.Warn || status == SelfCheckStatus.Failed || timing.reduce) 1f else 0.72f,
        animationSpec = timing.unitSpring(DshnMotion.Bouncy),
        label = "selfCheckScale"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (status) {
            SelfCheckStatus.Running -> {
                val track = cs.outlineVariant
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .drawWithCache {
                            val strokePx = 2.dp.toPx()
                            val inset = strokePx / 2f
                            val arcSize = Size(size.width - strokePx, size.height - strokePx)
                            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                            onDrawBehind {
                                drawArc(
                                    color = track,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = stroke
                                )
                                drawArc(
                                    color = palette.live,
                                    startAngle = if (timing.reduce) -90f else spinAngle.floatValue - 90f,
                                    sweepAngle = if (timing.reduce) 140f else 110f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = stroke
                                )
                            }
                        }
                )
            }
            SelfCheckStatus.Passed -> {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = semantic.success,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                )
            }
            SelfCheckStatus.Warn -> {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = semantic.warning,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                )
            }
            SelfCheckStatus.Failed -> {
                Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = cs.error,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                )
            }
            SelfCheckStatus.Idle, SelfCheckStatus.Skipped -> {
                Icon(
                    imageVector = Icons.Rounded.RemoveCircleOutline,
                    contentDescription = null,
                    tint = cs.outline,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

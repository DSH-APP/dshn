package dev.dshn.core.ui.catalog

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.dshn.app.data.AppThemeMode
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnLightState
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnTheme
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.LocalIsZh
import dev.dshn.core.ui.SecondaryScaffold
import dev.dshn.core.ui.SettingsDivider
import dev.dshn.core.ui.SettingsGroup
import dev.dshn.core.ui.SwitchRow
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.DshnSpring
import dev.dshn.core.ui.motion.LocalReduceMotion
import dev.dshn.core.ui.motion.ProvideDshnMotion
import dev.dshn.core.ui.motion.breathing
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.motion.rememberHaptics
import dev.dshn.core.ui.motion.rememberSystemAnimationsEnabled
import dev.dshn.core.ui.motion.riseIn
import dev.dshn.core.ui.motion.shakeOnce
import dev.dshn.core.ui.motion.shimmer
import dev.dshn.core.ui.motion.statusLight
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Developer page showing every motion token, modifier, haptic and colour of the UI standard, one cell each.
 * The switches at the top (dark, reduce motion, slow ×4) only affect this page.
 * It shows many loops at once on purpose, so it is the one screen exempt from the loop budget (standard §9.5).
 */
@Composable
fun MotionCatalogScreen(onBack: () -> Unit) {
    val appDark = LocalDshnColors.current.isDark
    val isZh = LocalIsZh.current
    var dark by rememberSaveable { mutableStateOf(appDark) }
    var reduce by rememberSaveable { mutableStateOf(false) }
    var slow by rememberSaveable { mutableStateOf(false) }
    CatalogSystemBars(dark = dark, appDark = appDark)

    DshnTheme(themeMode = if (dark) AppThemeMode.DARK else AppThemeMode.LIGHT) {
        CompositionLocalProvider(LocalIsZh provides isZh) {
            ProvideDshnMotion(reduceMotion = reduce, timeScale = if (slow) 4f else 1f) {
                SecondaryScaffold(
                    title = tr("动效目录", "Motion catalog"),
                    subtitle = tr("开发用 · 第 1 批地基 + 第 2 批对话核心", "Developer tool · batch 1 foundation + batch 2 chat core"),
                    onBack = onBack
                ) { inner ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = DshnSpace.ScreenEdge,
                            end = DshnSpace.ScreenEdge,
                            top = inner.calculateTopPadding() + DshnSpace.X2,
                            bottom = inner.calculateBottomPadding() + DshnSpace.X6
                        ),
                        verticalArrangement = Arrangement.spacedBy(DshnSpace.X3)
                    ) {
                        item(key = "controls") {
                            ControlsCell(
                                dark = dark,
                                reduce = reduce,
                                slow = slow,
                                onDark = { dark = it },
                                onReduce = { reduce = it },
                                onSlow = { slow = it }
                            )
                        }
                        batch2CatalogCells()
                        item(key = "timing") { TimingCell() }
                        item(key = "springs") { SpringsCell() }
                        item(key = "press") { PressCell() }
                        item(key = "light") { StatusLightCell() }
                        item(key = "breath") { BreathingCell() }
                        item(key = "shimmer") { ShimmerCell() }
                        item(key = "shake") { ShakeCell() }
                        item(key = "rise") { RiseCell() }
                        item(key = "haptics") { HapticsCell() }
                        item(key = "colors") { ColorsCell() }
                        item(key = "tokens") { TokensCell() }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shared bits

@Composable
internal fun CatalogCell(
    title: String,
    spec: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = DshnShape.M,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalDshnColors.current.cardBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(DshnSpace.X3),
            verticalArrangement = Arrangement.spacedBy(DshnSpace.X3)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(spec, style = DshnType.LabelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun CellNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun fmt1(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

/**
 * The page's own dark switch also flips the status and navigation bar icons, and leaving the page restores the
 * app's. MainActivity sets them only from the app theme, so without this the icons vanish on the opposite background.
 * Applied from a LaunchedEffect so it lands after MainActivity's own LaunchedEffect when both start together
 * (for example after a rotation).
 */
@Composable
private fun CatalogSystemBars(dark: Boolean, appDark: Boolean) {
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window }
    val differs = dark != appDark
    LaunchedEffect(window, differs, dark) {
        if (window != null && differs) setLightSystemBars(window, light = !dark)
    }
    DisposableEffect(window, differs, appDark) {
        onDispose {
            if (window != null && differs) setLightSystemBars(window, light = !appDark)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Light (dark-icon) or dark (light-icon) system bars. Sets both the Android 11+ appearance bits and the legacy
 * flags, as WindowInsetsControllerCompat does on API 30, because Android 11 still honours the legacy flags that
 * enableEdgeToEdge set.
 */
@Suppress("DEPRECATION")
private fun setLightSystemBars(window: Window, light: Boolean) {
    val appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    window.insetsController?.setSystemBarsAppearance(if (light) appearance else 0, appearance)
    val legacy = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    val decor = window.decorView
    decor.systemUiVisibility = if (light) {
        decor.systemUiVisibility or legacy
    } else {
        decor.systemUiVisibility and legacy.inv()
    }
}

/** Seconds of content time while [running]; slow motion stretches it like the rest of the page. */
@Composable
private fun rememberElapsedSeconds(running: Boolean, resetKey: Any?): Float {
    val timing = currentMotionTiming()
    var elapsed by remember(resetKey) { mutableLongStateOf(0L) }
    LaunchedEffect(running, resetKey, timing) {
        if (!running) return@LaunchedEffect
        val start = SystemClock.uptimeMillis() - (elapsed * timing.timeScale).toLong()
        while (true) {
            elapsed = ((SystemClock.uptimeMillis() - start) / timing.timeScale).toLong()
            delay(100)
        }
    }
    return elapsed / 1000f
}

// ---------------------------------------------------------------------------------------------
// Cells

@Composable
private fun ControlsCell(
    dark: Boolean,
    reduce: Boolean,
    slow: Boolean,
    onDark: (Boolean) -> Unit,
    onReduce: (Boolean) -> Unit,
    onSlow: (Boolean) -> Unit
) {
    val haptics = rememberHaptics()
    val systemOn = rememberSystemAnimationsEnabled()
    val effective = LocalReduceMotion.current
    val toggle = { on: Boolean -> haptics(if (on) DshnHaptic.ToggleOn else DshnHaptic.ToggleOff) }
    SettingsGroup(
        title = null,
        footer = if (systemOn) {
            tr(
                "当前生效：减少动效${if (effective) "开" else "关"}。系统动画开着。",
                "In effect: reduce motion ${if (effective) "on" else "off"}. System animations are on."
            )
        } else {
            tr(
                "系统关掉了动画，本页按“减少动效”显示。",
                "System animations are off, so this page shows reduced motion."
            )
        }
    ) {
        SwitchRow(
            title = tr("深色", "Dark"),
            checked = dark,
            onCheckedChange = { onDark(it); toggle(it) }
        )
        SettingsDivider(indent = 14.dp)
        SwitchRow(
            title = tr("减少动效", "Reduce motion"),
            subtitle = tr("循环停下，形变改成短淡入淡出", "Loops stop, shape changes become short fades"),
            checked = reduce,
            onCheckedChange = { onReduce(it); toggle(it) }
        )
        SettingsDivider(indent = 14.dp)
        SwitchRow(
            title = tr("慢放 ×4", "Slow motion ×4"),
            subtitle = tr("所有时长乘 4，看清曲线", "Every duration ×4"),
            checked = slow,
            onCheckedChange = { onSlow(it); toggle(it) }
        )
    }
}

@Composable
private fun TimingCell() {
    val timing = currentMotionTiming()
    var round by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(round, timing) {
        if (round == 0) return@LaunchedEffect
        progress.snapTo(0f)
        if (timing.reduce) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(1f, tween(timing.anim(DshnMotion.Long), easing = LinearEasing))
        }
    }
    CatalogCell(
        title = tr("时长与曲线", "Durations & easing"),
        spec = tr(
            "micro 100 · short 180 · medium 260 · long 380 · 拍 1200 ms；退场 = 进场 × 0.8（380 → ${DshnMotion.exitOf(DshnMotion.Long)}）",
            "micro 100 · short 180 · medium 260 · long 380 · beat 1200 ms; exit = enter × 0.8 (380 → ${DshnMotion.exitOf(DshnMotion.Long)})"
        )
    ) {
        Row(Modifier.fillMaxWidth()) {
            EasingPlot(tr("标准", "Standard"), DshnMotion.Standard, { progress.value }, Modifier.weight(1f))
            EasingPlot(tr("进场", "Enter"), DshnMotion.Enter, { progress.value }, Modifier.weight(1f))
            EasingPlot(tr("退场", "Exit"), DshnMotion.Exit, { progress.value }, Modifier.weight(1f))
            EasingPlot(tr("呼吸", "Breath"), DshnMotion.Breath, { progress.value }, Modifier.weight(1f))
        }
        TextButton(onClick = { round++ }) { Text(tr("播放 380ms", "Play 380 ms")) }
    }
}

@Composable
private fun EasingPlot(label: String, easing: Easing, progress: () -> Float, modifier: Modifier = Modifier) {
    val frame = MaterialTheme.colorScheme.outlineVariant
    val curveColor = MaterialTheme.colorScheme.primary
    val dotColor = DshnLight.colors.liveTail
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DshnSpace.X1)
    ) {
        Spacer(
            Modifier
                .size(64.dp)
                .drawWithCache {
                    val inset = 4.dp.toPx()
                    val w = size.width - inset * 2
                    val h = size.height - inset * 2
                    val curve = Path().apply {
                        for (i in 0..32) {
                            val x = i / 32f
                            val px = inset + x * w
                            val py = inset + (1f - easing.transform(x)) * h
                            if (i == 0) moveTo(px, py) else lineTo(px, py)
                        }
                    }
                    val frameStroke = Stroke(1.dp.toPx())
                    val curveStroke = Stroke(2.dp.toPx())
                    val radius = 4.dp.toPx()
                    onDrawBehind {
                        drawRect(frame, style = frameStroke)
                        drawPath(curve, curveColor, style = curveStroke)
                        val p = progress().coerceIn(0f, 1f)
                        drawCircle(
                            dotColor,
                            radius = radius,
                            center = Offset(inset + p * w, inset + (1f - easing.transform(p)) * h)
                        )
                    }
                }
        )
        Text(
            label,
            style = DshnType.LabelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SpringsCell() {
    var toggled by remember { mutableStateOf(false) }
    // Largest overshoot of the four (Bouncy, about 8%): every track keeps that much room at both ends.
    val overshootRoom = listOf(DshnMotion.Snappy, DshnMotion.Bouncy, DshnMotion.Gentle, DshnMotion.Firm)
        .maxOf { it.overshoot() }
        .toFloat()
    CatalogCell(
        title = tr("弹簧", "Springs"),
        spec = tr("阻尼 / 刚度；约耗时 = 收敛到 0.2% 以内，按公式现算", "damping / stiffness; settle = within 0.2%, computed live")
    ) {
        SpringTrack("Snappy", tr("利落", "snappy"), DshnMotion.Snappy, toggled, overshootRoom)
        SpringTrack("Bouncy", tr("轻弹", "bouncy"), DshnMotion.Bouncy, toggled, overshootRoom)
        SpringTrack("Gentle", tr("柔和", "gentle"), DshnMotion.Gentle, toggled, overshootRoom)
        SpringTrack("Firm", tr("稳", "firm"), DshnMotion.Firm, toggled, overshootRoom)
        TextButton(onClick = { toggled = !toggled }) { Text(tr("播放", "Play")) }
    }
}

@Composable
private fun SpringTrack(name: String, nickname: String, spring: DshnSpring, toggled: Boolean, overshootRoom: Float) {
    val timing = currentMotionTiming()
    val fraction = remember { Animatable(if (toggled) 1f else 0f) }
    LaunchedEffect(toggled, timing) {
        fraction.animateTo(if (toggled) 1f else 0f, timing.spring(spring))
    }
    val settle = remember(spring, timing.timeScale) { spring.settleMillis(timeScale = timing.timeScale) }
    val overshootPercent = remember(spring) { spring.overshoot() * 100.0 }
    val summary = "${spring.dampingRatio} / ${spring.stiffness.roundToInt()} · " +
        tr("约 $settle ms · 过冲 ${fmt1(overshootPercent)}%", "≈ $settle ms · overshoot ${fmt1(overshootPercent)}%")
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val knobColor = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(DshnSpace.X1)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$name $nickname",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(96.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                summary,
                style = DshnType.LabelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
        ) {
            val knobSize = 16.dp
            // A spring overshoots past 1 on the way out and below 0 on the way back, so the rest positions sit
            // [overshootRoom] in from both ends and the knob never leaves the track (or the card's clip).
            val available: Dp = maxWidth - knobSize
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(trackColor, DshnShape.Full)
            )
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset {
                        // Clamped: replaying mid-flight can overshoot a little more than a start from rest.
                        val position = ((overshootRoom + fraction.value) / (1f + 2f * overshootRoom)).coerceIn(0f, 1f)
                        IntOffset((available.toPx() * position).roundToInt(), 0)
                    }
                    .size(knobSize)
                    .background(knobColor, DshnShape.Full)
            )
        }
    }
}

@Composable
private fun PressCell() {
    CatalogCell(
        title = tr("按下反馈", "Press feedback"),
        spec = tr("按钮缩到 0.92，卡片 0.98；100ms 缩小，松手 Snappy 弹回", "Buttons 0.92, cards 0.98; 100 ms down, Snappy back")
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X3),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val buttonSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .pressFeedback(buttonSource, haptic = DshnHaptic.KeyTap)
                    .heightIn(min = DshnSpace.TouchTarget)
                    .background(MaterialTheme.colorScheme.primary, DshnShape.Full)
                    .clickable(interactionSource = buttonSource, indication = ripple(), onClick = {})
                    .padding(horizontal = DshnSpace.X5),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    tr("按钮", "Button"),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
            val cardSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pressFeedback(cardSource, pressedScale = DshnMotion.PressScaleLarge)
                    .heightIn(min = 56.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer, DshnShape.M)
                    .clickable(interactionSource = cardSource, indication = ripple(), onClick = {})
                    .padding(horizontal = DshnSpace.X4),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    tr("整张卡片或整行", "A whole card or row"),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun lightLabel(state: DshnLightState): String = when (state) {
    DshnLightState.Quiet -> tr("空闲", "Idle")
    DshnLightState.Live -> tr("运行中", "Running")
    DshnLightState.Thinking -> tr("思考中", "Thinking")
    DshnLightState.Waiting -> tr("等你确认", "Needs you")
    DshnLightState.Done -> tr("已完成", "Done")
    DshnLightState.Failed -> tr("失败", "Failed")
}

@Composable
private fun lightNote(state: DshnLightState, reduce: Boolean): String = if (reduce) {
    tr("减少动效：只留静态描边，不转、不发光、不抖。", "Reduced motion: static outline only, no sweep, glow or shake.")
} else {
    when (state) {
        DshnLightState.Quiet -> tr("安静：没有光，只有普通描边。", "Quiet: no light, plain outline.")
        DshnLightState.Live -> tr(
            "运行中：蓝到青流光，2 拍一圈；20 秒后光晕淡出，降到 4 拍一圈。",
            "Running: blue-to-cyan sweep, one lap per 2 beats; after 20 s the glow fades and it slows to 4 beats."
        )
        DshnLightState.Thinking -> tr(
            "思考中：卡片不发光，紫色微光在思考块上（见“微光”）。",
            "Thinking: the card stays dark; the violet shimmer lives on the thinking block."
        )
        DshnLightState.Waiting -> tr(
            "等你确认：琥珀色整圈呼吸，2 拍一次；读屏会主动播报。",
            "Needs you: amber ring breathing every 2 beats; announced to screen readers."
        )
        DshnLightState.Done -> tr(
            "完成：绿色描边 900ms 后淡出；Agent 自己的进度不震动。",
            "Done: green outline fades after 900 ms; the agent's own progress never vibrates."
        )
        DshnLightState.Failed -> tr(
            "失败：红色描边，卡片抖一次，配拒绝震动；读屏会主动播报。",
            "Failed: red outline, one shake, reject haptic; announced to screen readers."
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusLightCell() {
    val haptics = rememberHaptics()
    val reduce = LocalReduceMotion.current
    var state by remember { mutableStateOf(DshnLightState.Live) }
    var failures by remember { mutableIntStateOf(0) }
    var quickCalm by remember { mutableStateOf(false) }
    val seconds = rememberElapsedSeconds(running = state == DshnLightState.Live, resetKey = state)
    val label = lightLabel(state)
    // Words in the body font and digits alone in the number style (§3): monospace spreads Chinese out.
    val statusWords = if (state == DshnLightState.Failed) tr("失败 · 退出码", "Failed · exit") else label
    val statusNumber = when (state) {
        DshnLightState.Live -> "${fmt1(seconds.toDouble())}s"
        DshnLightState.Failed -> "1"
        else -> null
    }
    val lit = state != DshnLightState.Quiet && state != DshnLightState.Thinking

    CatalogCell(
        title = tr("状态光", "Status light"),
        spec = tr("光 = Agent 正在干活的地方；同屏只亮一处；每种光都配文字", "Light = where the agent works; one light per screen; always with words")
    ) {
        Surface(
            shape = DshnShape.M,
            color = MaterialTheme.colorScheme.surface,
            border = if (lit) null else BorderStroke(1.dp, LocalDshnColors.current.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .shakeOnce(failures.takeIf { it > 0 })
                .statusLight(
                    state = state,
                    shape = DshnShape.M,
                    stateLabel = label,
                    calmAfterMillis = if (quickCalm) 3_000L else DshnMotion.CalmAfterMillis
                )
        ) {
            Column(
                modifier = Modifier.padding(DshnSpace.X3),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(DshnSpace.X2))
                    Text(
                        tr("运行命令", "Run command"),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(DshnSpace.X2))
                    Text(
                        statusWords,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline()
                    )
                    if (statusNumber != null) {
                        Spacer(Modifier.width(DshnSpace.X1))
                        Text(
                            statusNumber,
                            style = DshnType.NumberMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.alignByBaseline()
                        )
                    }
                }
                Text(
                    "$ pnpm install",
                    style = DshnType.CodeSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2),
            verticalArrangement = Arrangement.spacedBy(DshnSpace.X2)
        ) {
            DshnLightState.entries.forEach { option ->
                FilterChip(
                    selected = option == state,
                    onClick = {
                        state = option
                        if (option == DshnLightState.Failed) {
                            failures++
                            haptics(DshnHaptic.Reject)
                        }
                    },
                    label = { Text(lightLabel(option), maxLines = 1) }
                )
            }
            FilterChip(
                selected = quickCalm,
                onClick = { quickCalm = !quickCalm },
                label = { Text(tr("收敛提前到 3 秒", "Calm after 3 s"), maxLines = 1) }
            )
        }
        CellNote(lightNote(state, reduce))
    }
}

@Composable
private fun BreathingCell() {
    val semantic = LocalDshnColors.current
    val wait = DshnLight.colors.wait
    CatalogCell(
        title = tr("呼吸", "Breathing"),
        spec = tr(
            "2 拍一次，全屏共用一个节拍；只让点、描边和底色呼吸，字不跟着变淡；减少动效时停在最亮",
            "One breath per 2 beats, one shared beat; dots, outlines and tints only, never text; holds at full when reduced"
        )
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DshnSpace.X3),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .breathing()
                    .background(wait, DshnShape.Full)
            )
            Box(contentAlignment = Alignment.Center) {
                // Only the tint breathes; the words stay fully readable.
                Box(
                    Modifier
                        .matchParentSize()
                        .breathing(minAlpha = 0.45f, maxAlpha = 1f)
                        .background(semantic.warningContainer, DshnShape.Full)
                )
                Text(
                    tr("等你确认", "Waiting for you"),
                    color = semantic.onWarningContainer,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = DshnSpace.X3, vertical = 6.dp)
                )
            }
            Box(
                Modifier
                    .size(10.dp)
                    .breathing()
                    .background(wait, DshnShape.Full)
            )
        }
    }
}

@Composable
private fun ShimmerCell() {
    val palette = DshnLight.colors
    var thinking by remember { mutableStateOf(true) }
    var round by remember { mutableIntStateOf(0) }
    val seconds = rememberElapsedSeconds(running = thinking, resetKey = round)
    val wholeSeconds = seconds.roundToInt().coerceAtLeast(1)
    CatalogCell(
        title = tr("微光（思考中）", "Shimmer (thinking)"),
        spec = tr("1.33 拍一扫，只扫文字和骨架条本身；20 秒后降到 4 拍一扫；减少动效时不扫", "One sweep per 1.33 beats over glyphs and bars only; 4 beats after 20 s; none when reduced")
    ) {
        Surface(
            shape = DshnShape.M,
            color = palette.think.copy(alpha = 0.09f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(DshnSpace.X3),
                verticalArrangement = Arrangement.spacedBy(DshnSpace.X2)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = palette.thinkText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (thinking) tr("思考中", "Thinking") else tr("已思考 $wholeSeconds 秒", "Thought for $wholeSeconds s"),
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.thinkText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .shimmer(enabled = thinking)
                    )
                    if (thinking) {
                        Text(
                            "${fmt1(seconds.toDouble())}s",
                            style = DshnType.NumberMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                if (thinking) {
                    listOf(1f, 0.82f, 0.56f).forEach { fraction ->
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(8.dp)
                                .shimmer()
                                .background(palette.think.copy(alpha = 0.18f), DshnShape.Full)
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
            TextButton(onClick = { round++; thinking = true }) { Text(tr("开始思考", "Start")) }
            TextButton(onClick = { thinking = false }) { Text(tr("思考结束", "Finish")) }
        }
    }
}

@Composable
private fun ShakeCell() {
    val haptics = rememberHaptics()
    var shakes by remember { mutableIntStateOf(0) }
    CatalogCell(
        title = tr("抖一次", "Shake once"),
        spec = tr("约 420ms，配拒绝震动；绝不循环；减少动效时不抖", "≈ 420 ms with the reject haptic; never loops; none when reduced")
    ) {
        Surface(
            shape = DshnShape.S,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier
                .fillMaxWidth()
                .shakeOnce(shakes.takeIf { it > 0 })
        ) {
            Text(
                tr("配对码不对，请重新输入", "Wrong pairing code, try again"),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(DshnSpace.X3)
            )
        }
        TextButton(onClick = { shakes++; haptics(DshnHaptic.Reject) }) { Text(tr("触发", "Trigger")) }
    }
}

@Composable
private fun RiseCell() {
    var round by remember { mutableIntStateOf(0) }
    CatalogCell(
        title = tr("升起与错开", "Rise & stagger"),
        spec = tr("上移 14dp 加淡入，260ms 进场曲线；每项错开 30ms，前 6 项依次出现", "Rises 14dp while fading in, 260 ms enter curve; 30 ms apart, first 6 items")
    ) {
        key(round) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(8) { index ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .riseIn(index = index)
                            .heightIn(min = 36.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainer, DshnShape.S)
                            .padding(horizontal = DshnSpace.X3),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            tr("第 ${index + 1} 项", "Item ${index + 1}"),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "+${DshnMotion.staggerDelay(index)} ms",
                            style = DshnType.NumberMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        TextButton(onClick = { round++ }) { Text(tr("再来一次", "Replay")) }
    }
}

@Composable
private fun HapticsCell() {
    val haptics = rememberHaptics()
    val events = listOf(
        DshnHaptic.Confirm to tr("批准", "Approve"),
        DshnHaptic.Reject to tr("拒绝", "Reject"),
        DshnHaptic.KeyTap to tr("发送", "Send"),
        DshnHaptic.ToggleOn to tr("开关开", "Toggle on"),
        DshnHaptic.ToggleOff to tr("开关关", "Toggle off"),
        DshnHaptic.Tick to tr("按住刻度", "Hold tick"),
        DshnHaptic.GestureStart to tr("开始录音", "Start voice"),
        DshnHaptic.GestureEnd to tr("结束录音", "Stop voice"),
        DshnHaptic.LongPress to tr("长按", "Long press")
    )
    val sdk = Build.VERSION.SDK_INT
    CatalogCell(
        title = tr("触感", "Haptics"),
        spec = tr("只给你做的动作和必须知道的结果；Agent 自己的进度不震；系统关掉触摸反馈时不震", "Only your own actions and must-know results; the agent's progress never vibrates; respects the system switch")
    ) {
        events.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
                row.forEach { (event, label) ->
                    Surface(
                        onClick = { haptics(event) },
                        shape = DshnShape.S,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier
                                .heightIn(min = 56.dp)
                                .padding(horizontal = DshnSpace.X2, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                DshnHaptics.constantName(event),
                                style = DshnType.LabelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        CellNote(
            if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                tr("Android $sdk：开关和刻度用新常量。", "Android $sdk: toggles and ticks use the new constants.")
            } else {
                tr("Android $sdk：开关和刻度退回 CLOCK_TICK（新常量要 Android 14）。", "Android $sdk: toggles and ticks fall back to CLOCK_TICK (new ones need Android 14).")
            }
        )
    }
}

@Composable
private fun ColorsCell() {
    val palette = DshnLight.colors
    val semantic = LocalDshnColors.current
    val scheme = MaterialTheme.colorScheme
    CatalogCell(
        title = tr("颜色", "Colours"),
        spec = tr("状态光只在有事发生时出现；小字对比度至少 4.5:1", "Status colours only while something happens; small text at least 4.5:1")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
            Swatch(Brush.horizontalGradient(listOf(palette.live, palette.liveTail)), tr("运行中", "Live"), Modifier.weight(1f))
            Swatch(SolidColor(palette.think), tr("思考中", "Think"), Modifier.weight(1f))
            Swatch(SolidColor(palette.wait), tr("等确认", "Wait"), Modifier.weight(1f))
            Swatch(SolidColor(palette.done), tr("完成", "Done"), Modifier.weight(1f))
            Swatch(SolidColor(palette.failed), tr("失败", "Fail"), Modifier.weight(1f))
        }
        ContrastSample(tr("等你确认", "Waiting for you"), semantic.onWarningContainer, semantic.warningContainer, scheme.surface)
        ContrastSample(tr("高风险 · 删除后无法恢复", "High risk · cannot be undone"), scheme.onErrorContainer, scheme.errorContainer, scheme.surface)
        ContrastSample(tr("思考中", "Thinking"), palette.thinkText, palette.think.copy(alpha = 0.09f), scheme.surface)
        ContrastSample(tr("低风险 · 读取文件", "Low risk · read files"), palette.brandText, scheme.primary.copy(alpha = 0.12f), scheme.surface)
        ContrastSample(
            tr("仅允许本次（文字蓝做底）", "Allow once (text blue fill)"),
            if (semantic.isDark) scheme.onPrimary else Color.White,
            palette.brandText,
            scheme.surface
        )
    }
}

@Composable
private fun Swatch(brush: Brush, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DshnSpace.X1)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(brush, DshnShape.XS)
        )
        Text(
            label,
            style = DshnType.LabelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ContrastSample(text: String, foreground: Color, background: Color, backdrop: Color) {
    val ratio = DshnLight.contrastRatio(foreground, background, backdrop)
    val ok = ratio >= 4.5
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Surface(shape = DshnShape.Full, color = background) {
                Text(
                    text,
                    color = foreground,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = DshnSpace.X3, vertical = 6.dp)
                )
            }
        }
        Spacer(Modifier.width(DshnSpace.X2))
        Text(
            "${fmt1(ratio)}:1 ${if (ok) "✓" else "✗"}",
            style = DshnType.NumberMedium,
            color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            maxLines = 1
        )
    }
}

@Composable
private fun TokensCell() {
    val accent = MaterialTheme.colorScheme.primary
    CatalogCell(
        title = tr("间距 · 圆角 · 字体", "Spacing · radius · type"),
        spec = tr("4dp 网格；圆角 5 档加全圆；数字和代码等宽", "4dp grid; five radii plus full; numbers and code monospace")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(DshnSpace.X1)) {
            listOf(
                "X1" to DshnSpace.X1, "X2" to DshnSpace.X2, "X3" to DshnSpace.X3, "X4" to DshnSpace.X4,
                "X5" to DshnSpace.X5, "X6" to DshnSpace.X6, "X8" to DshnSpace.X8
            ).forEach { (name, value) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$name ${value.value.roundToInt()}",
                        style = DshnType.CodeSmall,
                        modifier = Modifier.width(56.dp),
                        maxLines = 1
                    )
                    Box(
                        Modifier
                            .width(value * 4)
                            .height(8.dp)
                            .background(accent.copy(alpha = 0.6f), DshnShape.Full)
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(DshnSpace.X2)) {
            listOf(
                "XS 8" to DshnShape.XS, "S 12" to DshnShape.S, "M 16" to DshnShape.M,
                "L 22" to DshnShape.L, "XL 28" to DshnShape.XL, "Full" to DshnShape.Full
            ).forEach { (name, shape) ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(DshnSpace.X1)
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .background(accent.copy(alpha = 0.08f), shape)
                            .border(1.5.dp, accent, shape)
                    )
                    Text(name, style = DshnType.LabelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(DshnSpace.X1)) {
            Text(tr("标签 LabelSmall 11/14", "Label LabelSmall 11/14"), style = DshnType.LabelSmall)
            Text("$ du -sh uploads/*   CodeSmall 12/18", style = DshnType.CodeSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("00:42 · 37% · 1,284 tok", style = DshnType.NumberMedium, maxLines = 1)
        }
    }
}

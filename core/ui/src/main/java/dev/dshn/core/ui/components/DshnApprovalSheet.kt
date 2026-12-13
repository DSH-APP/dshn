package dev.dshn.core.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.InfoBanner
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.StatusPill
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.motion.riseIn
import dev.dshn.core.ui.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One extra approval option tucked inside the "More options" disclosure of [DshnApprovalSheet]. */
data class ApprovalMoreOption(
    val label: String,
    val testTag: String? = null,
    val isWarning: Boolean = false,
    val onClick: () -> Unit
)

/** Fallback option item when the agent does not expose standard allow/reject options. */
data class ApprovalCustomOption(
    val label: String,
    val isPrimaryAllow: Boolean = false,
    val isSecondaryAllow: Boolean = false,
    val testTag: String? = null,
    val onClick: () -> Unit
)

/**
 * Bottom-anchored tool approval sheet replacing the system AlertDialog (UI standard §5.5, §9.4, §11.4, §11.8).
 *
 * - Enters over Long (380 ms, Enter curve) with content fading in after 150 ms; exits over exitOf(Long) = 304 ms.
 * - Low/Medium risk: primary button is "Allow once" in text-blue (`DshnLight.colors.brandText`, 5.3:1 contrast).
 * - High risk: primary button is [DshnHoldToConfirmButton] (900 ms hold / 2-tap assistive).
 * - Broader grants ("Allow tool in this chat", "Allow for this chat", "Auto-allow all") fold cleanly into the
 *   Gentle-expanding "More options" tray alongside "Cancel".
 * - When the agent omits a standard allow option, renders [customOptions] in order.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DshnApprovalSheet(
    requestKey: Any,
    risk: ApprovalRiskAssessment,
    title: String,
    codeText: String,
    onCancel: () -> Unit,
    sessionLabel: String? = null,
    toolName: String? = null,
    requestedSandboxMode: String? = null,
    justification: String? = null,
    hasStandardAllow: Boolean = true,
    hasStandardReject: Boolean = true,
    onAllowOnce: (() -> Unit)? = null,
    onReject: (() -> Unit)? = null,
    moreOptions: List<ApprovalMoreOption> = emptyList(),
    customOptions: List<ApprovalCustomOption> = emptyList(),
    warningBannerText: String? = null,
    warningBannerTone: PillTone = PillTone.WARNING,
    extraBadgeText: String? = null,
    extraBadgeTone: PillTone = PillTone.ERROR,
    allowOnceTestTag: String = "acp_permission_allow_once",
    rejectTestTag: String = "acp_permission_reject",
    moreToggleTestTag: String = "acp_permission_more_toggle",
    cancelTestTag: String = "acp_permission_cancel",
    showCancelButton: Boolean = true
) {
    val timing = currentMotionTiming()
    val semantic = LocalDshnColors.current
    val palette = DshnLight.colors
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val sheetProgress = remember(requestKey) { Animatable(0f) }
    val contentAlpha = remember(requestKey) { Animatable(0f) }
    var moreExpanded by remember(requestKey) { mutableStateOf(false) }
    var decided by remember(requestKey) { mutableStateOf(false) }

    LaunchedEffect(requestKey) {
        if (timing.reduce) {
            sheetProgress.animateTo(1f, tween(timing.reducedFade(), easing = LinearEasing))
            contentAlpha.snapTo(1f)
        } else {
            launch {
                sheetProgress.animateTo(1f, timing.tween(DshnMotion.Long, DshnMotion.Enter))
            }
            launch {
                delay(timing.anim(150).toLong())
                contentAlpha.animateTo(1f, timing.tween(220, DshnMotion.Standard))
            }
        }
    }

    fun dismissAndRun(haptic: DshnHaptic? = null, action: () -> Unit) {
        if (decided) return
        decided = true
        if (haptic != null) DshnHaptics.perform(view, haptic)
        scope.launch {
            if (timing.reduce) {
                sheetProgress.animateTo(0f, tween(timing.reducedFade(), easing = LinearEasing))
            } else {
                launch { contentAlpha.animateTo(0f, timing.tween(120, DshnMotion.Exit)) }
                sheetProgress.animateTo(
                    0f,
                    timing.tween(DshnMotion.exitOf(DshnMotion.Long), DshnMotion.Exit)
                )
            }
            action()
        }
    }

    val moreChevronRot by animateFloatAsState(
        targetValue = if (moreExpanded) 180f else 0f,
        animationSpec = timing.spring(DshnMotion.Snappy),
        label = "approvalMoreChevron"
    )

    val (riskBg, riskFg, riskIcon) = when (risk.level) {
        ApprovalRiskLevel.HIGH -> Triple(cs.errorContainer, cs.onErrorContainer, Icons.Rounded.WarningAmber)
        ApprovalRiskLevel.MEDIUM -> Triple(semantic.warningContainer, semantic.onWarningContainer, Icons.Rounded.Shield)
        ApprovalRiskLevel.LOW -> Triple(
            palette.live.copy(alpha = if (semantic.isDark) 0.16f else 0.12f),
            palette.brandText,
            Icons.Rounded.Shield
        )
    }
    val riskText = tr(risk.reasonZh, risk.reasonEn)

    Dialog(
        onDismissRequest = { dismissAndRun { onCancel() } },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val scrimAlpha = (if (semantic.isDark) 0.54f else 0.34f) * sheetProgress.value
        val scrimInteraction = remember { MutableInteractionSource() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha.coerceIn(0f, 1f)))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = { dismissAndRun { onCancel() } }
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            val sheetInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = DshnShape.XL,
                color = cs.surface,
                shadowElevation = 12.dp,
                border = if (semantic.isDark) BorderStroke(1.dp, semantic.cardBorder) else null,
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = sheetProgress.value
                        if (timing.reduce) {
                            alpha = p
                        } else {
                            val s = 0.88f + 0.12f * p
                            scaleX = s
                            scaleY = s
                            translationY = (1f - p) * 64.dp.toPx()
                            alpha = (p * 1.4f).coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                    }
                    .clickable(
                        interactionSource = sheetInteraction,
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = DshnSpace.X4, vertical = DshnSpace.X4)
                        .graphicsLayer { alpha = contentAlpha.value }
                        .animateContentSize(animationSpec = timing.spring(DshnMotion.Gentle)),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Grab handle
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(width = 36.dp, height = 4.dp)
                            .clip(DshnShape.Full)
                            .background(cs.outlineVariant)
                    )

                    // Risk pill + metadata chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(color = riskBg, shape = DshnShape.Full) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = riskIcon,
                                    contentDescription = null,
                                    tint = riskFg,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = riskText,
                                    style = DshnType.LabelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = riskFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (!sessionLabel.isNullOrBlank()) {
                            StatusPill(
                                text = tr("对话：$sessionLabel", "Chat: $sessionLabel"),
                                tone = PillTone.INFO,
                                showDot = true
                            )
                        }
                        if (!toolName.isNullOrBlank()) {
                            StatusPill(text = toolName, tone = PillTone.NEUTRAL)
                        }
                        if (!requestedSandboxMode.isNullOrBlank()) {
                            StatusPill(
                                text = tr("权限：$requestedSandboxMode", "Mode: $requestedSandboxMode"),
                                tone = PillTone.WARNING
                            )
                        }
                        if (!extraBadgeText.isNullOrBlank()) {
                            StatusPill(
                                text = extraBadgeText,
                                tone = extraBadgeTone,
                                showDot = true
                            )
                        }
                    }

                    // Action title / summary
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface
                    )

                    if (!justification.isNullOrBlank()) {
                        Text(
                            text = tr("说明：$justification", "Reason: $justification"),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }

                    // Command / target preview box
                    if (codeText.isNotBlank()) {
                        Surface(
                            color = semantic.codeBg,
                            shape = DshnShape.S,
                            border = BorderStroke(1.dp, semantic.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SelectionContainer {
                                Text(
                                    text = codeText,
                                    modifier = Modifier
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(DshnSpace.X3),
                                    style = DshnType.CodeSmall,
                                    color = cs.onSurface
                                )
                            }
                        }
                    }

                    if (!warningBannerText.isNullOrBlank()) {
                        InfoBanner(text = warningBannerText, tone = warningBannerTone)
                    }

                    Spacer(Modifier.height(2.dp))

                    if (hasStandardAllow && onAllowOnce != null) {
                        // Primary row: Reject + Allow once (or Hold-to-approve for HIGH risk)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasStandardReject && onReject != null) {
                                val rejectInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    onClick = { dismissAndRun(DshnHaptic.Reject) { onReject() } },
                                    enabled = !decided,
                                    interactionSource = rejectInteraction,
                                    shape = DshnShape.Full,
                                    color = cs.surfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = DshnSpace.TouchTarget)
                                        .pressFeedback(rejectInteraction, DshnMotion.PressScale)
                                        .testTag(rejectTestTag)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = DshnSpace.X3, vertical = DshnSpace.X3)
                                    ) {
                                        Text(
                                            text = tr("拒绝", "Reject"),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (risk.level == ApprovalRiskLevel.HIGH) {
                                DshnHoldToConfirmButton(
                                    onConfirmed = { dismissAndRun { onAllowOnce() } },
                                    actionLabel = tr("批准：$title", "Approve: $title"),
                                    enabled = !decided,
                                    modifier = Modifier
                                        .weight(1.5f)
                                        .testTag(allowOnceTestTag)
                                )
                            } else {
                                val allowInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    onClick = { dismissAndRun(DshnHaptic.Confirm) { onAllowOnce() } },
                                    enabled = !decided,
                                    interactionSource = allowInteraction,
                                    shape = DshnShape.Full,
                                    color = palette.brandText,
                                    modifier = Modifier
                                        .weight(1.5f)
                                        .heightIn(min = DshnSpace.TouchTarget)
                                        .pressFeedback(allowInteraction, DshnMotion.PressScale)
                                        .testTag(allowOnceTestTag)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = DshnSpace.X4, vertical = DshnSpace.X3)
                                    ) {
                                        Text(
                                            text = tr("仅允许本次", "Allow once"),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (semantic.isDark) cs.onPrimary else Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (risk.level == ApprovalRiskLevel.HIGH) {
                            Text(
                                text = if (moreOptions.isNotEmpty()) {
                                    tr(
                                        "高风险操作默认需按住 900ms 逐次确认；如需调整放行范围可点下方「更多选项」。",
                                        "High-risk actions require holding 900 ms each time. Open \"More options\" below to change scope."
                                    )
                                } else {
                                    tr(
                                        "高风险操作需按住 900ms 逐次确认，确保不会误点放行。",
                                        "High-risk actions require holding 900 ms each time to prevent accidental approval."
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }

                        // Footer row: "More options" toggle + optional "Cancel"
                        if (moreOptions.isNotEmpty() || showCancelButton) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (moreOptions.isNotEmpty()) {
                                    TextButton(
                                        onClick = { moreExpanded = !moreExpanded },
                                        enabled = !decided,
                                        modifier = Modifier
                                            .heightIn(min = DshnSpace.TouchTarget)
                                            .testTag(moreToggleTestTag)
                                    ) {
                                        Text(
                                            text = tr("更多选项", "More options"),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = cs.onSurfaceVariant
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .graphicsLayer { rotationZ = moreChevronRot }
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.width(1.dp))
                                }

                                if (showCancelButton) {
                                    TextButton(
                                        onClick = { dismissAndRun { onCancel() } },
                                        enabled = !decided,
                                        modifier = Modifier
                                            .heightIn(min = DshnSpace.TouchTarget)
                                            .testTag(cancelTestTag)
                                    ) {
                                        Text(
                                            text = tr("取消本轮", "Cancel"),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (moreExpanded && moreOptions.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                moreOptions.forEachIndexed { idx, opt ->
                                    val optInteraction = remember { MutableInteractionSource() }
                                    Surface(
                                        onClick = {
                                            dismissAndRun(DshnHaptic.Confirm) { opt.onClick() }
                                        },
                                        enabled = !decided,
                                        interactionSource = optInteraction,
                                        shape = DshnShape.S,
                                        color = if (opt.isWarning) cs.errorContainer else semantic.subtleBg,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = DshnSpace.TouchTarget)
                                            .riseIn(index = idx)
                                            .pressFeedback(optInteraction, DshnMotion.PressScaleLarge)
                                            .then(if (opt.testTag != null) Modifier.testTag(opt.testTag) else Modifier)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = opt.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = if (opt.isWarning) cs.onErrorContainer else cs.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // Fallback list when the agent did not provide a standard allow option (UI standard §9.4).
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (opt in customOptions) {
                                val optInteraction = remember { MutableInteractionSource() }
                                val useHold = risk.level == ApprovalRiskLevel.HIGH && (opt.isPrimaryAllow || opt.isSecondaryAllow)
                                if (useHold) {
                                    DshnHoldToConfirmButton(
                                        onConfirmed = { dismissAndRun { opt.onClick() } },
                                        idleLabel = tr("按住：${opt.label}", "Hold: ${opt.label}"),
                                        assistiveIdleLabel = tr("点两次：${opt.label}", "Tap twice: ${opt.label}"),
                                        actionLabel = opt.label,
                                        enabled = !decided,
                                        modifier = Modifier.then(if (opt.testTag != null) Modifier.testTag(opt.testTag) else Modifier)
                                    )
                                } else {
                                    val bg = when {
                                        opt.isPrimaryAllow -> palette.brandText
                                        opt.isSecondaryAllow -> cs.secondaryContainer
                                        else -> cs.surfaceVariant
                                    }
                                    val fg = when {
                                        opt.isPrimaryAllow -> if (semantic.isDark) cs.onPrimary else Color.White
                                        opt.isSecondaryAllow -> cs.onSecondaryContainer
                                        else -> cs.onSurface
                                    }
                                    Surface(
                                        onClick = {
                                            val h = if (opt.isPrimaryAllow || opt.isSecondaryAllow) DshnHaptic.Confirm else DshnHaptic.Reject
                                            dismissAndRun(h) { opt.onClick() }
                                        },
                                        enabled = !decided,
                                        interactionSource = optInteraction,
                                        shape = DshnShape.Full,
                                        color = bg,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = DshnSpace.TouchTarget)
                                            .pressFeedback(optInteraction, DshnMotion.PressScaleLarge)
                                            .then(if (opt.testTag != null) Modifier.testTag(opt.testTag) else Modifier)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = DshnSpace.X4, vertical = DshnSpace.X3),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = opt.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = fg,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                TextButton(
                                    onClick = { dismissAndRun { onCancel() } },
                                    enabled = !decided,
                                    modifier = Modifier
                                        .heightIn(min = DshnSpace.TouchTarget)
                                        .testTag("acp_permission_cancel")
                                ) {
                                    Text(
                                        text = tr("取消本轮", "Cancel"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

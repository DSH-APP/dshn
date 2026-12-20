package dev.dshn.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.app.acp.AcpConfigOption
import dev.dshn.app.data.AcpApprovalPolicy
import dev.dshn.app.data.AsrMode
import dev.dshn.app.runtime.AsrEngine
import dev.dshn.app.runtime.ContainerUploads
import dev.dshn.app.runtime.ContextInspectSnapshot
import dev.dshn.app.runtime.RuntimeLifecycleState
import dev.dshn.app.runtime.SessionApprovalSnapshot
import dev.dshn.app.runtime.SlashCommandDescriptor
import dev.dshn.app.runtime.UiImageAttachment
import dev.dshn.app.runtime.UiPendingUpload
import dev.dshn.app.runtime.VoiceUiState
import dev.dshn.core.ui.DshnLight
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.PillTone
import dev.dshn.core.ui.components.DshnAnchoredMenuReveal
import dev.dshn.core.ui.components.DshnAttachMenuAnchor
import dev.dshn.core.ui.components.DshnSendButton
import dev.dshn.core.ui.components.DshnStaggeredMenuItem
import dev.dshn.core.ui.components.DshnSwitch
import dev.dshn.core.ui.components.DshnVoiceOrb
import dev.dshn.core.ui.components.SendButtonMode
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnHaptics
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr
import java.util.Locale

@Composable
internal fun runtimeStateLabel(state: RuntimeLifecycleState): Pair<String, PillTone> = when (state) {
    RuntimeLifecycleState.HEALTHY -> tr("就绪", "Ready") to PillTone.SUCCESS
    RuntimeLifecycleState.STARTING -> tr("正在启动", "Starting") to PillTone.WARNING
    RuntimeLifecycleState.DEGRADED -> tr("运行不稳定", "Degraded") to PillTone.WARNING
    RuntimeLifecycleState.STOPPING -> tr("正在停止", "Stopping") to PillTone.NEUTRAL
    RuntimeLifecycleState.STOPPED -> tr("未启动", "Stopped") to PillTone.NEUTRAL
    RuntimeLifecycleState.ERROR -> tr("出错", "Error") to PillTone.ERROR
}

internal fun optionKind(opt: AcpConfigOption): String {
    val key = "${opt.id} ${opt.category} ${opt.name}".lowercase()
    return when {
        "model" in key -> "model"
        "effort" in key || "reason" in key || "think" in key || "thought" in key -> "effort"
        else -> "other"
    }
}

internal fun currentChoiceName(opt: AcpConfigOption): String =
    opt.choices.firstOrNull { it.value == opt.currentValue }?.name ?: opt.currentValue

/**
 * Whether the pinned context indicator in the composer toolbar has comfortable room to display the
 * percentage label next to the ring without squeezing the approval + plan chips.
 */
internal fun shouldShowContextPercentInToolbar(screenWidthDp: Int, fontScale: Float): Boolean =
    screenWidthDp >= 440 && fontScale <= 1.15f

@Composable
internal fun SlashSuggestions(input: String, commands: List<SlashCommandDescriptor>, onPick: (String) -> Unit) {
    if (!input.startsWith("/") || input.contains(' ') || commands.isEmpty()) return
    val query = input.removePrefix("/").lowercase()
    val matches = commands.filter { it.name.lowercase().contains(query) }.take(6)
    if (matches.isEmpty()) return
    val semantic = LocalDshnColors.current
    DshnAnchoredMenuReveal(pivotX = 0.5f, pivotY = 1f) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            shape = DshnShape.M,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, semantic.cardBorder),
            shadowElevation = 4.dp
        ) {
            Column(Modifier.padding(vertical = 4.dp)) {
                matches.forEachIndexed { idx, cmd ->
                    DshnStaggeredMenuItem(index = idx, fromBottom = true) {
                        val rowInteraction = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressFeedback(rowInteraction, DshnMotion.PressScaleLarge, haptic = DshnHaptic.KeyTap)
                                .clickable(interactionSource = rowInteraction, indication = null) { onPick(cmd.name) }
                                .heightIn(min = DshnSpace.TouchTarget)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "/${cmd.name}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (cmd.description.isNotBlank()) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    cmd.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Composer(
    onHeight: (Dp) -> Unit,
    value: String,
    onValueChange: (String) -> Unit,
    pendingImages: List<UiImageAttachment>,
    attachingImage: Boolean,
    pendingFiles: List<UiPendingUpload> = emptyList(),
    attachingFile: Boolean = false,
    voiceState: VoiceUiState,
    onPickAlbum: () -> Unit = {},
    onPickCamera: () -> Unit = {},
    onPickFile: () -> Unit = {},
    onRemoveImage: (String) -> Unit,
    onRemoveFile: (String) -> Unit = {},
    onStartVoiceRecording: () -> Unit,
    onStopVoiceAndTranscribe: () -> Unit,
    onFinishSystemDictation: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onStartSystemDictation: () -> Unit,
    onSetTtsVoice: (String) -> Unit,
    onSetAutoReadAloud: (Boolean) -> Unit,
    onSetAsrMode: (AsrMode) -> Unit,
    currentAsrEngine: AsrEngine,
    onStopSpeaking: () -> Unit,
    enabled: Boolean,
    canSend: Boolean,
    streaming: Boolean,
    readOnly: Boolean,
    sessionAttached: Boolean,
    configOptions: List<AcpConfigOption>,
    approvalPolicy: AcpApprovalPolicy,
    sessionApprovals: SessionApprovalSnapshot,
    onSetApprovalPolicy: (AcpApprovalPolicy) -> Unit,
    onToggleSessionTrustAll: (Boolean) -> Unit,
    onRevokeToolApproval: (String) -> Unit,
    onClearSessionApprovals: () -> Unit,
    planMode: dev.dshn.app.runtime.UiPlanModeState = dev.dshn.app.runtime.UiPlanModeState(),
    onTogglePlanMode: (Boolean) -> Unit = {},
    usageUsed: Long,
    usageSize: Long,
    contextInspect: ContextInspectSnapshot?,
    contextInspectLoading: Boolean,
    contextInspectError: String?,
    onInspectContext: () -> Unit,
    onCopy: (label: String, text: String) -> Unit,
    onSetOption: SetConfigOption,
    configKey: Any?,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    val semantic = LocalDshnColors.current
    val timing = currentMotionTiming()
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    var attachMenuExpanded by remember { mutableStateOf(false) }
    var inputFocused by remember { mutableStateOf(false) }
    val showContextPercent = shouldShowContextPercentInToolbar(configuration.screenWidthDp, configuration.fontScale)
    val composerBorderColor by animateColorAsState(
        targetValue = when {
            voiceState.recording -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
            inputFocused && enabled -> MaterialTheme.colorScheme.primary.copy(alpha = if (semantic.isDark) 0.55f else 0.45f)
            else -> semantic.cardBorder
        },
        animationSpec = timing.tween(DshnMotion.Short),
        label = "composerBorder"
    )
    val stripEnter = if (timing.reduce) {
        fadeIn(tween(timing.reducedFade(), easing = LinearEasing))
    } else {
        expandVertically(timing.spring(DshnMotion.Gentle)) + fadeIn(timing.tween(DshnMotion.Short, DshnMotion.Enter))
    }
    val stripExit = if (timing.reduce) {
        fadeOut(tween(timing.reducedFade(), easing = LinearEasing))
    } else {
        shrinkVertically(timing.tween(DshnMotion.exitOf(DshnMotion.Medium), DshnMotion.Exit)) +
            fadeOut(timing.tween(DshnMotion.exitOf(DshnMotion.Short), DshnMotion.Exit))
    }
    Surface(
        modifier = Modifier
            .onSizeChanged { with(density) { onHeight(it.height.toDp() + 16.dp) } }
            .fillMaxWidth()
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = DshnShape.XL,
        color = semantic.composerBg,
        border = BorderStroke(1.dp, composerBorderColor),
        shadowElevation = if (semantic.isDark) 0.dp else if (inputFocused) 5.dp else 3.dp
    ) {
        Column(Modifier.padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 8.dp)) {
            // Pending Vision image attachments + container file uploads strip
            AnimatedVisibility(
                visible = pendingImages.isNotEmpty() || attachingImage || pendingFiles.isNotEmpty() || attachingFile,
                enter = stripEnter,
                exit = stripExit
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 4.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (img in pendingImages) {
                        key(img.id) {
                            PendingImageThumb(img = img, onRemove = { onRemoveImage(img.id) })
                        }
                    }
                    if (attachingImage) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(DshnShape.S)
                                .background(semantic.subtleBg),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }
                    for (file in pendingFiles) {
                        PendingFileChip(file = file, onRemove = { onRemoveFile(file.id) })
                    }
                    if (attachingFile) {
                        Surface(
                            shape = DshnShape.S,
                            color = semantic.subtleBg,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }

            // Live Voice Recording / Transcribing bar (DSH 0.3.0-rc.1 voice input)
            AnimatedVisibility(
                visible = voiceState.recording || voiceState.transcribing,
                enter = stripEnter,
                exit = stripExit
            ) {
                Surface(
                    shape = DshnShape.M,
                    color = if (voiceState.recording) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    else semantic.subtleBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (voiceState.recording) {
                            DshnVoiceOrb(
                                recording = true,
                                amplitude = voiceState.amplitude,
                                size = 38.dp,
                                iconSize = 16.dp
                            )
                            val secs = (voiceState.durationMs / 1000L).toInt()
                            val timeStr = String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    tr("正在录音", "Recording"),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.alignByBaseline()
                                )
                                Text(
                                    timeStr,
                                    style = DshnType.NumberMedium,
                                    modifier = Modifier.alignByBaseline()
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            val cancelInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = onCancelVoiceRecording,
                                interactionSource = cancelInteraction,
                                modifier = Modifier
                                    .size(DshnSpace.TouchTarget)
                                    .pressFeedback(cancelInteraction, DshnMotion.PressScale)
                                    .testTag("chat_voice_cancel_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = tr("取消录音", "Cancel"), modifier = Modifier.size(18.dp))
                            }
                            val finishInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    if (voiceState.activeEngine == AsrEngine.SYSTEM) onFinishSystemDictation()
                                    else onStopVoiceAndTranscribe()
                                },
                                interactionSource = finishInteraction,
                                shape = CircleShape,
                                color = DshnLight.colors.brandText,
                                modifier = Modifier
                                    .size(40.dp)
                                    .pressFeedback(finishInteraction, DshnMotion.PressScale, haptic = DshnHaptic.GestureEnd)
                                    .testTag("chat_voice_finish_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = tr("完成转写", "Finish & transcribe"),
                                        tint = if (semantic.isDark) MaterialTheme.colorScheme.onPrimary else Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                tr("正在识别语音并插入输入框…", "Transcribing speech to draft…"),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            // Cloud ASR failed: offer a one-tap switch to the system recognizer (the user must speak
            // again -- cloud audio cannot be replayed into the system recognizer). AUTO mode shows this
            // alongside the one-time auto-switch banner from VoiceManager; CLOUD mode never auto-switches
            // and relies entirely on this inline action.
            val voiceCloudFailedError = voiceState.error
            var lastCloudFailedError by remember { mutableStateOf("") }
            if (voiceCloudFailedError != null) {
                lastCloudFailedError = voiceCloudFailedError
            }
            AnimatedVisibility(
                visible = !voiceState.recording && !voiceState.transcribing && voiceState.cloudAsrFailed && voiceCloudFailedError != null,
                enter = stripEnter,
                exit = stripExit
            ) {
                Surface(
                    shape = DshnShape.S,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 6.dp)
                        .testTag("chat_voice_cloud_failed_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            voiceCloudFailedError ?: lastCloudFailedError,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = onStartSystemDictation,
                            modifier = Modifier.testTag("chat_voice_use_system_action")
                        ) {
                            Text(tr("改用系统语音识别", "Use system voice"), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { inputFocused = it.isFocused }
                    .padding(start = 6.dp, top = 8.dp, bottom = 6.dp, end = 8.dp)
                    .testTag("chat_composer_input"),
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                if (readOnly) tr("只读对话，不能发送", "Read-only chat")
                                else if (pendingImages.isNotEmpty() || pendingFiles.isNotEmpty()) tr("补充说明，或直接发送附件", "Add a caption, or send the attachments directly")
                                else tr("给 DSH 发消息，输入 / 使用命令", "Message DSH, or type / for commands"),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        inner()
                    }
                }
            )
            // One toolbar row: [+ attach] [scrollable approval/other-option/context chips]
            // [speaker] [mic] [send]. Model/effort moved to the top bar's ModelStatusPill; the old
            // per-row model chip and image-only attach button are gone (see the DSHN redesign SPEC).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("composer_action_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!readOnly) {
                    DshnAttachMenuAnchor(
                        expanded = attachMenuExpanded,
                        onExpandedChange = { attachMenuExpanded = it },
                        onPickAlbum = onPickAlbum,
                        onPickCamera = onPickCamera,
                        onPickFile = onPickFile,
                        enabled = enabled && !streaming && !attachingImage && !attachingFile,
                        hasAttachments = pendingImages.isNotEmpty() || pendingFiles.isNotEmpty(),
                        buttonTestTag = "chat_attach_button"
                    )
                }
                if (!readOnly) {
                    ComposerChipScroller(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 1.dp, end = 2.dp),
                        rowTag = "composer_action_chips",
                        hintTag = "composer_action_chips_scroll_hint"
                    ) {
                        ApprovalPolicyMenuChip(
                            policy = approvalPolicy,
                            sessionApprovals = sessionApprovals,
                            sessionAttached = sessionAttached,
                            onSetPolicy = onSetApprovalPolicy,
                            onToggleSessionTrustAll = onToggleSessionTrustAll,
                            onRevokeTool = onRevokeToolApproval,
                            onClearSessionApprovals = onClearSessionApprovals
                        )
                        if (sessionAttached && planMode.available) {
                            PlanModeToggleChip(
                                state = planMode,
                                onToggle = { onTogglePlanMode(!planMode.effectiveActive) }
                            )
                        }
                        key(configKey) {
                            val groups = groupComposerConfigOptions(configOptions)
                            for (opt in groups.others) {
                                key(opt.id) { OptionMenuChip(opt, onSetOption) }
                            }
                        }
                    }
                    // Pin the context ring outside the horizontal scroller so it stays cleanly
                    // visible on 360dp-393dp phones instead of sitting clipped under the scroll fade.
                    if (usageSize > 0L || sessionAttached) {
                        ContextUsageMenuChip(
                            used = usageUsed,
                            size = usageSize,
                            snapshot = contextInspect,
                            loading = contextInspectLoading,
                            error = contextInspectError,
                            onInspect = onInspectContext,
                            onCopy = onCopy,
                            showPercent = showContextPercent
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (!readOnly) {
                    VoiceSettingsIconButton(
                        voiceState = voiceState,
                        currentAsrEngine = currentAsrEngine,
                        onSetTtsVoice = onSetTtsVoice,
                        onSetAutoReadAloud = onSetAutoReadAloud,
                        onSetAsrMode = onSetAsrMode,
                        onStartSystemDictation = onStartSystemDictation,
                        onStopSpeaking = onStopSpeaking
                    )
                    Spacer(Modifier.width(2.dp))
                }
                val hasDraftOrAttachments = value.isNotBlank() || pendingImages.isNotEmpty() || pendingFiles.isNotEmpty()
                val buttonMode = when {
                    streaming -> SendButtonMode.Stop
                    !readOnly && voiceState.recording -> SendButtonMode.Recording
                    hasDraftOrAttachments || readOnly -> SendButtonMode.Send
                    else -> SendButtonMode.Mic
                }
                val buttonEnabled = when (buttonMode) {
                    SendButtonMode.Stop -> true
                    SendButtonMode.Send -> canSend
                    SendButtonMode.Mic, SendButtonMode.Recording -> enabled && !voiceState.transcribing
                }
                val buttonTag = when (buttonMode) {
                    SendButtonMode.Stop -> "chat_stop_button"
                    SendButtonMode.Send -> "chat_send_button"
                    SendButtonMode.Mic, SendButtonMode.Recording -> "chat_voice_input_button"
                }
                DshnSendButton(
                    mode = buttonMode,
                    enabled = buttonEnabled,
                    onClick = {
                        when (buttonMode) {
                            SendButtonMode.Stop -> onStop()
                            SendButtonMode.Send -> if (canSend) onSend()
                            SendButtonMode.Mic -> onStartVoiceRecording()
                            SendButtonMode.Recording -> {
                                if (voiceState.activeEngine == AsrEngine.SYSTEM) onFinishSystemDictation()
                                else onStopVoiceAndTranscribe()
                            }
                        }
                    },
                    modifier = Modifier.testTag(buttonTag)
                )
            }
        }
    }
}

/**
 * One horizontally scrollable row of composer chips. When the chips are wider than the row, a fade
 * at the trailing edge hints that more can be scrolled into view (testTag [hintTag]).
 */
@Composable
private fun ComposerChipScroller(
    modifier: Modifier,
    rowTag: String,
    hintTag: String,
    content: @Composable RowScope.() -> Unit
) {
    val semantic = LocalDshnColors.current
    val scroll = rememberScrollState()
    val showHint by remember { derivedStateOf { scroll.canScrollForward } }
    Box(modifier = modifier.height(IntrinsicSize.Min)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scroll)
                .testTag(rowTag),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            content()
            // Trailing room so the fade never covers the last chip once it is scrolled into view, and
            // so the last glyph of a tight-fitting chip (e.g. the context-usage percentage) always has
            // a few dp of slack before the clip boundary instead of sitting flush against it.
            Spacer(Modifier.width(if (showHint) 14.dp else 4.dp))
        }
        if (showHint) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(20.dp)
                    .fillMaxHeight()
                    .testTag(hintTag)
                    .background(
                        Brush.horizontalGradient(listOf(semantic.composerBg.copy(alpha = 0f), semantic.composerBg))
                    )
            )
        }
    }
}

@Composable
private fun PendingImageThumb(img: UiImageAttachment, onRemove: () -> Unit) {
    val bmp = rememberAttachmentThumbnail(img, with(LocalDensity.current) { 56.dp.roundToPx() })
    Box(modifier = Modifier.size(60.dp)) {
        Surface(
            shape = DshnShape.S,
            border = BorderStroke(1.dp, LocalDshnColors.current.cardBorder),
            modifier = Modifier.size(56.dp).align(Alignment.BottomStart)
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = img.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp)
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
        }
        Surface(
            onClick = onRemove,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .size(20.dp)
                .align(Alignment.TopEnd)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, contentDescription = tr("移除图片", "Remove image"), modifier = Modifier.size(13.dp))
            }
        }
    }
}

/** A pending container-upload chip: file icon, ellipsized name, formatted size, remove button. */
@Composable
private fun PendingFileChip(file: UiPendingUpload, onRemove: () -> Unit) {
    val semantic = LocalDshnColors.current
    Surface(
        shape = DshnShape.S,
        color = semantic.subtleBg,
        border = BorderStroke(1.dp, semantic.cardBorder),
        modifier = Modifier.heightIn(min = 44.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                Icons.Rounded.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.widthIn(max = 120.dp)) {
                Text(
                    file.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    ContainerUploads.formatSize(file.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = onRemove,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(18.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, contentDescription = tr("移除文件", "Remove file"), modifier = Modifier.size(12.dp))
                }
            }
        }
    }
}

/**
 * Speaker icon button for voice settings (auto-read + TTS voice + ASR engine). Deliberately a lone
 * icon -- not a capsule merged with the mic -- per the redesign feedback that speaker and mic must
 * stay two separate icons placed next to each other.
 */
@Composable
private fun VoiceSettingsIconButton(
    voiceState: VoiceUiState,
    currentAsrEngine: AsrEngine,
    onSetTtsVoice: (String) -> Unit,
    onSetAutoReadAloud: (Boolean) -> Unit,
    onSetAsrMode: (AsrMode) -> Unit,
    onStartSystemDictation: () -> Unit,
    onStopSpeaking: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val activeSpeaking = voiceState.speakingMessageId != null
    val active = activeSpeaking || voiceState.autoReadAloud
    val label = when {
        activeSpeaking -> tr("正在朗读，点按停止", "Speaking, tap to stop")
        voiceState.autoReadAloud -> tr("自动朗读已开启，点按设置", "Auto read is on, tap for settings")
        else -> tr("语音设置", "Voice settings")
    }
    val semantic = LocalDshnColors.current
    val voiceBtnInteraction = remember { MutableInteractionSource() }
    Box {
        Surface(
            onClick = { if (activeSpeaking) onStopSpeaking() else expanded = true },
            interactionSource = voiceBtnInteraction,
            shape = CircleShape,
            color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else Color.Transparent,
            modifier = Modifier
                .size(40.dp)
                .pressFeedback(voiceBtnInteraction, DshnMotion.PressScale)
                .testTag("chat_voice_menu_chip")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    if (activeSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = label,
                    modifier = Modifier.size(20.dp),
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = DshnShape.M,
            containerColor = MaterialTheme.colorScheme.surface,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, semantic.cardBorder)
        ) {
            DshnAnchoredMenuReveal(pivotX = 1f, pivotY = 1f) {
                Column {
            DshnStaggeredMenuItem(index = 0, fromBottom = true) {
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr("自动朗读回复", "Auto read replies"), modifier = Modifier.weight(1f))
                            DshnSwitch(checked = voiceState.autoReadAloud, onCheckedChange = { onSetAutoReadAloud(it) })
                        }
                    },
                    onClick = { onSetAutoReadAloud(!voiceState.autoReadAloud) }
                )
            }
            HorizontalDivider(color = semantic.cardBorder)
            DshnStaggeredMenuItem(index = 1, fromBottom = true) {
                DropdownMenuItem(
                    text = { Text(tr("DeepSeek 女声 (Stella)", "DeepSeek Stella (Female)")) },
                    leadingIcon = {
                        if (voiceState.ttsVoice == VoiceUiState.VOICE_STELLA) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    onClick = { onSetTtsVoice(VoiceUiState.VOICE_STELLA); expanded = false }
                )
            }
            DshnStaggeredMenuItem(index = 2, fromBottom = true) {
                DropdownMenuItem(
                    text = { Text(tr("DeepSeek 男声 (Tide)", "DeepSeek Tide (Male)")) },
                    leadingIcon = {
                        if (voiceState.ttsVoice == VoiceUiState.VOICE_TIDE) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    onClick = { onSetTtsVoice(VoiceUiState.VOICE_TIDE); expanded = false }
                )
            }
            DshnStaggeredMenuItem(index = 3, fromBottom = true) {
                DropdownMenuItem(
                    text = { Text(tr("Android 系统朗读引擎", "Android System TTS")) },
                    leadingIcon = {
                        if (voiceState.ttsVoice == VoiceUiState.VOICE_SYSTEM) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    onClick = { onSetTtsVoice(VoiceUiState.VOICE_SYSTEM); expanded = false }
                )
            }
            HorizontalDivider(color = semantic.cardBorder)
            Text(
                tr(
                    "语音识别引擎 · 当前：" + when {
                        currentAsrEngine == AsrEngine.CLOUD -> "云端"
                        voiceState.asrMode == AsrMode.AUTO -> "系统（自动选择）"
                        else -> "系统"
                    },
                    "Speech recognition · Active: " + when {
                        currentAsrEngine == AsrEngine.CLOUD -> "Cloud"
                        voiceState.asrMode == AsrMode.AUTO -> "System (auto)"
                        else -> "System"
                    }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)
            )
            DshnStaggeredMenuItem(index = 4, fromBottom = true) {
                DropdownMenuItem(
                    text = { Text(tr("自动（优先云端，失败用系统）", "Auto (cloud first, then system)")) },
                    leadingIcon = {
                        if (voiceState.asrMode == AsrMode.AUTO) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    modifier = Modifier.testTag("chat_voice_menu_asr_mode_auto"),
                    onClick = { onSetAsrMode(AsrMode.AUTO); expanded = false }
                )
            }
            DshnStaggeredMenuItem(index = 5, fromBottom = true) {
                DropdownMenuItem(
                    text = { Text(tr("仅 DeepSeek 云端", "DeepSeek Cloud only")) },
                    leadingIcon = {
                        if (voiceState.asrMode == AsrMode.CLOUD) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    modifier = Modifier.testTag("chat_voice_menu_asr_mode_cloud"),
                    onClick = { onSetAsrMode(AsrMode.CLOUD); expanded = false }
                )
            }
            DropdownMenuItem(
                text = { Text(tr("仅系统语音识别", "System recognition only")) },
                leadingIcon = {
                    if (voiceState.asrMode == AsrMode.SYSTEM) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                },
                modifier = Modifier.testTag("chat_voice_menu_asr_mode_system"),
                onClick = { onSetAsrMode(AsrMode.SYSTEM); expanded = false }
            )
            HorizontalDivider(color = semantic.cardBorder)
            DropdownMenuItem(
                text = { Text(tr("立即用系统语音听写 (免 Key)", "Dictate now with system voice")) },
                leadingIcon = { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp)) },
                onClick = { expanded = false; onStartSystemDictation() }
            )
                }
            }
        }
    }
}

/**
 * DSH 0.3.0-rc.1 Plan Mode toggle pill inside [ComposerChipScroller].
 * Mirrors `ctx.planMode` (`active` + optional `pending` state awaiting next step) and uses
 * Claude's design tokens ([DshnShape.Pill], [DshnMotion.PressScale]) for crisp 60/120Hz feedback.
 */
@Composable
private fun PlanModeToggleChip(
    state: dev.dshn.app.runtime.UiPlanModeState,
    onToggle: () -> Unit
) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val timing = currentMotionTiming()
    val view = LocalView.current
    val active = state.effectiveActive
    val isPending = state.pending != null && state.pending != state.active
    val interaction = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(
        targetValue = if (active) cs.primaryContainer.copy(alpha = 0.82f) else semantic.subtleBg,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "planChipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) cs.primary.copy(alpha = 0.55f) else semantic.cardBorder,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "planChipBorder"
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) cs.primary else cs.onSurfaceVariant,
        animationSpec = timing.tween(DshnMotion.Short),
        label = "planChipContent"
    )
    Surface(
        onClick = {
            DshnHaptics.toggle(view, !active)
            onToggle()
        },
        interactionSource = interaction,
        shape = DshnShape.Full,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .height(32.dp)
            .pressFeedback(interaction, DshnMotion.PressScale)
            .testTag("chat_plan_mode_chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                Icons.Rounded.EditNote,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = when {
                    isPending && active -> tr("计划中…", "Plan…")
                    active -> tr("计划模式", "Plan ON")
                    else -> tr("计划", "Plan")
                },
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

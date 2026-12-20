package dev.dshn.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dshn.app.runtime.UiGoalState
import dev.dshn.app.runtime.UiTodoItem
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnType
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.components.AgentDotState
import dev.dshn.core.ui.components.DshnStatusDot
import dev.dshn.core.ui.components.DshnTaskRail
import dev.dshn.core.ui.components.TaskRailCometTone
import dev.dshn.core.ui.components.TaskRailNodeState
import dev.dshn.core.ui.components.TaskRailStep
import dev.dshn.core.ui.motion.DshnHaptic
import dev.dshn.core.ui.motion.DshnMotion
import dev.dshn.core.ui.motion.currentMotionTiming
import dev.dshn.core.ui.motion.pressFeedback
import dev.dshn.core.ui.tr

/**
 * Compact DSH 0.3.0-rc.1 activity strip pinned cleanly above the conversation list whenever
 * the current session has an active autonomous `/goal` or live `todo_write` checklist.
 * Powered by [DshnTaskRail] and Claude's design tokens so 60/120Hz motion stays silky.
 */
@Composable
internal fun SessionActivityStrip(
    goal: UiGoalState?,
    todos: List<UiTodoItem>,
    streaming: Boolean,
    onControlGoal: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val timing = currentMotionTiming()
    val visible = goal != null || todos.isNotEmpty()
    // Preserve last non-empty state so exit animations collapse smoothly instead of flashing blank.
    var lastGoal by remember { mutableStateOf<UiGoalState?>(null) }
    var lastTodos by remember { mutableStateOf<List<UiTodoItem>>(emptyList()) }
    if (goal != null) lastGoal = goal
    if (todos.isNotEmpty()) lastTodos = todos
    val shownGoal = if (visible) goal else (goal ?: lastGoal)
    val shownTodos = if (visible) todos else todos.ifEmpty { lastTodos }
    val enterAnim = if (timing.reduce) {
        fadeIn(tween(timing.reducedFade(), easing = LinearEasing))
    } else {
        expandVertically(timing.spring(DshnMotion.Gentle)) + fadeIn(timing.tween(DshnMotion.Short, DshnMotion.Enter))
    }
    val exitAnim = if (timing.reduce) {
        fadeOut(tween(timing.reducedFade(), easing = LinearEasing))
    } else {
        shrinkVertically(timing.tween(DshnMotion.exitOf(DshnMotion.Medium), DshnMotion.Exit)) +
            fadeOut(timing.tween(DshnMotion.exitOf(DshnMotion.Short), DshnMotion.Exit))
    }
    AnimatedVisibility(
        visible = visible,
        enter = enterAnim,
        exit = exitAnim,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (shownGoal != null) {
                GoalStatusCard(
                    goal = shownGoal,
                    streaming = streaming,
                    onPause = { onControlGoal("pause") },
                    onResume = { onControlGoal("resume") },
                    onClear = { onControlGoal("clear") }
                )
            }
            if (shownTodos.isNotEmpty()) {
                TodoTaskRailCard(
                    todos = shownTodos,
                    streaming = streaming,
                    expandSpec = timing.tween(DshnMotion.Medium)
                )
            }
        }
    }
}

@Composable
private fun GoalStatusCard(
    goal: UiGoalState,
    streaming: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onClear: () -> Unit
) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val (phaseLabel, dotState) = when (goal.phase.lowercase()) {
        "active" -> tr("进行中", "Active") to if (streaming) AgentDotState.Busy else AgentDotState.Ready
        "paused" -> tr("已暂停", "Paused") to AgentDotState.Booting
        "blocked" -> tr("已阻塞", "Blocked") to AgentDotState.Error
        "complete" -> tr("已完成", "Complete") to AgentDotState.Ready
        else -> goal.phase to AgentDotState.Idle
    }
    val roundLabel = if (goal.maxGoalRounds > 0) {
        tr("第 ${goal.roundsStarted}/${goal.maxGoalRounds} 轮", "Round ${goal.roundsStarted}/${goal.maxGoalRounds}")
    } else null

    Surface(
        shape = DshnShape.M,
        color = cs.surface,
        border = BorderStroke(1.dp, semantic.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_goal_banner")
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.Flag,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = goal.objective,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = DshnShape.Full,
                    color = semantic.subtleBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        DshnStatusDot(
                            state = dotState,
                            dotSize = 6.dp
                        )
                        Text(
                            text = if (roundLabel != null) "$phaseLabel · $roundLabel" else phaseLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                if (goal.phase.equals("active", ignoreCase = true)) {
                    val pauseInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = onPause,
                        interactionSource = pauseInteraction,
                        modifier = Modifier
                            .size(40.dp)
                            .pressFeedback(pauseInteraction, DshnMotion.PressScale, haptic = DshnHaptic.KeyTap)
                            .testTag("chat_goal_pause")
                    ) {
                        Icon(
                            Icons.Rounded.Pause,
                            contentDescription = tr("暂停目标", "Pause goal"),
                            modifier = Modifier.size(18.dp),
                            tint = cs.onSurfaceVariant
                        )
                    }
                } else if (goal.phase.equals("paused", ignoreCase = true) || goal.phase.equals("blocked", ignoreCase = true)) {
                    val resumeInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = onResume,
                        interactionSource = resumeInteraction,
                        modifier = Modifier
                            .size(40.dp)
                            .pressFeedback(resumeInteraction, DshnMotion.PressScale, haptic = DshnHaptic.KeyTap)
                            .testTag("chat_goal_resume")
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = tr("继续目标", "Resume goal"),
                            modifier = Modifier.size(18.dp),
                            tint = cs.primary
                        )
                    }
                }
                val clearInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onClear,
                    interactionSource = clearInteraction,
                    modifier = Modifier
                        .size(40.dp)
                        .pressFeedback(clearInteraction, DshnMotion.PressScale, haptic = DshnHaptic.KeyTap)
                        .testTag("chat_goal_clear")
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = tr("清除目标", "Clear goal"),
                        modifier = Modifier.size(17.dp),
                        tint = cs.onSurfaceVariant
                    )
                }
            }
            if (!goal.blockedMessage.isNullOrBlank()) {
                Text(
                    text = goal.blockedMessage!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, start = 24.dp)
                )
            }
        }
    }
}

@Composable
private fun TodoTaskRailCard(
    todos: List<UiTodoItem>,
    streaming: Boolean,
    expandSpec: androidx.compose.animation.core.FiniteAnimationSpec<Float>
) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    val completedCount = todos.count { it.status.equals("completed", ignoreCase = true) }
    val activeItem = todos.firstOrNull { it.status.equals("in_progress", ignoreCase = true) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val headerInteraction = remember { MutableInteractionSource() }

    val activeIdx = todos.indexOfFirst { it.status.equals("in_progress", ignoreCase = true) }
    val activeStepId = if (activeIdx >= 0) "todo-$activeIdx" else null
    val steps = todos.mapIndexed { idx, item ->
        val nodeState = when (item.status.lowercase()) {
            "in_progress" -> TaskRailNodeState.Active
            "completed" -> TaskRailNodeState.Past
            else -> TaskRailNodeState.Past
        }
        TaskRailStep(
            id = "todo-$idx",
            nodeState = nodeState
        ) {
            val done = item.status.equals("completed", ignoreCase = true)
            val inProgress = item.status.equals("in_progress", ignoreCase = true)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (done) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = item.content,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (inProgress) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        done -> cs.onSurfaceVariant
                        inProgress -> cs.onSurface
                        else -> cs.onSurfaceVariant
                    },
                    textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    Surface(
        shape = DshnShape.M,
        color = cs.surface,
        border = BorderStroke(1.dp, semantic.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_todo_rail_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressFeedback(headerInteraction, DshnMotion.PressScale)
                    .clickable(
                        interactionSource = headerInteraction,
                        indication = null
                    ) { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.Checklist,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (activeItem != null && !expanded) {
                        activeItem.content
                    } else {
                        tr("任务清单", "Task Checklist")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = DshnShape.Full,
                    color = semantic.subtleBg
                ) {
                    Text(
                        text = "$completedCount/${todos.size}",
                        style = DshnType.NumberSmall,
                        color = if (completedCount == todos.size) cs.primary else cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.width(2.dp))
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = tr("展开或收起任务清单", "Toggle task checklist"),
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(expandSpec),
                exit = shrinkVertically() + fadeOut(expandSpec)
            ) {
                DshnTaskRail(
                    steps = steps,
                    activeStepId = activeStepId,
                    cometTone = TaskRailCometTone.Live,
                    turnActive = streaming || activeStepId != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 12.dp, bottom = 10.dp)
                )
            }
        }
    }
}

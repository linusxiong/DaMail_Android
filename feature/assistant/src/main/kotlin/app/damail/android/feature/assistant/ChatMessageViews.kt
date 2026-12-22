package app.damail.android.feature.assistant

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.ASSISTANT_STOPPED
import app.damail.android.core.model.AssistantContext
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.AssistantStep
import app.damail.android.core.model.AssistantStepStatus
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt
import app.damail.android.core.ui.R as CoreR

/** Everything a message row can do; one instance per screen so rows are skipped while it is unchanged. */
internal class ChatActions(
    val markdown: MarkdownStyle,
    val onOpenThread: (String) -> Unit,
    val onCitation: (Long) -> Unit,
    /** The email behind a citation if it was looked up before, for the first frame of its row. */
    val known: (Long) -> AssistantMessageRef?,
    /** The email behind a citation for the sources list; null when it is gone or the lookup failed. */
    val lookup: suspend (Long) -> AssistantMessageRef?,
    val onCopy: (String) -> Unit,
    val onShare: (String) -> Unit,
    val onRetry: () -> Unit,
    val onOpenOutbox: () -> Unit,
)

/** Hands [text] to the system share sheet. */
internal fun Context.shareText(text: String) {
    val chooser = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
    if (!isInActivity()) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(chooser)
    } catch (e: ActivityNotFoundException) {
        // Nothing can take text: the sheet has nothing to offer, so there is nothing to show either.
    }
}

private fun Context.isInActivity(): Boolean = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.any { it is Activity }

@Composable
internal fun ChatMessageRow(message: ChatMessage, isLast: Boolean, actions: ChatActions) {
    if (message.isUser) {
        UserBubble(message.message.content, message.message.context, actions.onOpenThread)
    } else {
        AssistantAnswer(message, isLast, actions)
    }
}

/**
 * The question: a bubble in the primary color with white text, like one's own messages in iMessage. It takes at most
 * 85% of the row (and always leaves the 48 dp start gap); the email it was asked about stays inside, above the text.
 */
@Composable
private fun UserBubble(text: String, context: AssistantContext?, onOpenThread: (String) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .bubbleWidth()
                .clip(RoundedCornerShape(BUBBLE_CORNER))
                .background(colors.primary)
                .padding(horizontal = BUBBLE_PADDING_H, vertical = BUBBLE_PADDING_V),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (context != null) {
                Row(
                    Modifier.clickable(role = Role.Button) { onOpenThread(context.threadId) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(DamailIcons.Mail, contentDescription = null, Modifier.size(16.dp), tint = colors.onPrimary)
                    Text(
                        context.subject.ifBlank { stringResource(R.string.assistant_no_subject) },
                        color = colors.onPrimary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(text, color = colors.onPrimary, fontSize = 16.sp, lineHeight = 22.sp)
        }
    }
}

/** At most [BUBBLE_SHARE] of the row, and never into the [BUBBLE_GAP] kept free on the start side. */
private fun Modifier.bubbleWidth(): Modifier = layout { measurable, constraints ->
    val widest =
        if (constraints.hasBoundedWidth) {
            minOf((constraints.maxWidth * BUBBLE_SHARE).roundToInt(), constraints.maxWidth - BUBBLE_GAP.roundToPx())
                .coerceAtLeast(constraints.minWidth)
        } else {
            constraints.maxWidth
        }
    val placeable = measurable.measure(constraints.copy(maxWidth = widest))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

@Composable
private fun AssistantAnswer(message: ChatMessage, isLast: Boolean, actions: ChatActions) {
    val m = message.message
    val thinking = m.thinking
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!message.streaming && !thinking.isNullOrBlank()) ThinkingBlock(thinking, m.thinkingMs)
        if (m.steps.isNotEmpty()) ToolSteps(m.steps, actions.onOpenOutbox)
        if (m.content.isNotEmpty()) {
            AssistantMarkdown(m.content, message.streaming, actions.markdown, Modifier.fillMaxWidth(), actions.onCopy)
        } else if (message.streaming && m.steps.none { it.status == AssistantStepStatus.Running }) {
            Thinking()
        }
        if (message.streaming) {
            if (m.content.isNotEmpty()) StreamingDot()
            return@Column
        }

        val failure = message.failure?.userMessage() ?: message.serverError
        if (failure != null) {
            FailureLine(failure, onRetry = if (isLast) actions.onRetry else null)
        } else if (message.stopped) {
            Text(stringResource(R.string.assistant_stopped), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
        }
        if (m.content.isNotEmpty()) {
            val cited = remember(m.content) { citedMessageIds(m.content) }
            AnswerSources(cited, actions.known, actions.lookup, actions.onCitation)
            AnswerActions(m.content, canRegenerate = isLast && failure == null, actions)
        }
    }
}

/** Waiting for the first words: the spinner and how long it has been, counted here so only this line redraws. */
@Composable
private fun Thinking() {
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(TICK_MILLIS)
            seconds++
        }
    }
    val label =
        if (seconds < 1) {
            stringResource(R.string.assistant_thinking)
        } else {
            pluralStringResource(R.plurals.assistant_thinking_seconds, seconds, seconds)
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 16.dp, strokeWidth = 2.dp, orbitingDotSize = 3.dp)
        Text(label, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
    }
}

/**
 * A dot that pulses under the text while the answer is still coming, like Claude's; gone when it finishes. It stands
 * still while it is out of sight: a long answer grows on below the screen, and a pulse nobody sees would still have the
 * whole page drawn again on every frame.
 */
@Composable
private fun StreamingDot() {
    var inSight by remember { mutableStateOf(false) }
    val alpha = if (inSight) rememberPulse() else null
    val color = MiuixTheme.colorScheme.onSurface
    // The alpha is read while drawing, so the pulse never recomposes the row.
    Box(
        Modifier
            .padding(vertical = 4.dp)
            .size(DOT_SIZE)
            .onVisibilityChanged { inSight = it }
            .graphicsLayer { this.alpha = alpha?.value ?: DOT_ALPHA_LOW }
            .background(color, CircleShape),
    )
}

@Composable
private fun rememberPulse(): State<Float> = rememberInfiniteTransition(label = "streaming dot").animateFloat(
    initialValue = DOT_ALPHA_LOW,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(tween(DOT_PULSE_MILLIS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
    label = "streaming dot alpha",
)

/** One short line, never a wall of text: the server's AI errors can carry a whole upstream response. */
@Composable
private fun FailureLine(text: String, onRetry: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text,
            Modifier.weight(1f),
            color = MiuixTheme.colorScheme.error,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (onRetry != null) TextButton(text = stringResource(CoreR.string.common_retry), onClick = onRetry)
    }
}

/**
 * Copy, share and (last answer only) regenerate. The icons are 20 dp in 44 dp targets; the row is pulled
 * back by the space between the target's edge and the first icon's ink, so the ink starts where the text does.
 */
@Composable
private fun AnswerActions(content: String, canRegenerate: Boolean, actions: ChatActions) {
    val tint = MiuixTheme.colorScheme.onSurfaceVariantActions
    Row(Modifier.offset(x = -ACTION_INSET)) {
        ActionButton(DamailIcons.Copy, stringResource(CoreR.string.common_copy), tint) { actions.onCopy(content) }
        ActionButton(DamailIcons.Share, stringResource(R.string.assistant_share), tint) { actions.onShare(content) }
        if (canRegenerate) ActionButton(DamailIcons.Refresh, stringResource(R.string.assistant_regenerate), tint, actions.onRetry)
    }
}

@Composable
private fun ActionButton(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick, minWidth = ACTION_TARGET, minHeight = ACTION_TARGET) {
        Icon(icon, contentDescription = description, Modifier.size(ACTION_ICON), tint = tint)
    }
}

/**
 * The tool calls of an answer: a single line while running ("Search mail: bills…") or when done
 * ("Completed 3 steps"), one line per step when tapped open.
 */
@Composable
private fun ToolSteps(steps: List<AssistantStep>, onOpenDrafts: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val running = steps.lastOrNull { it.status == AssistantStepStatus.Running }
    val failed = steps.count { it.status == AssistantStepStatus.Error && it.summary != ASSISTANT_STOPPED }
    val subdued = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column {
        Row(
            Modifier
                .clickable(role = Role.Button) { expanded = !expanded }
                .heightIn(min = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (running != null) {
                InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 16.dp, strokeWidth = 2.dp, orbitingDotSize = 3.dp)
                Text("${running.label}…", color = subdued, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(
                    pluralStringResource(R.plurals.assistant_steps_done, steps.size, steps.size) +
                        if (failed > 0) pluralStringResource(R.plurals.assistant_steps_failed, failed, failed) else "",
                    color = subdued,
                    fontSize = 14.sp,
                )
                Icon(
                    DamailIcons.ExpandMore,
                    contentDescription = null,
                    Modifier.size(18.dp).rotate(if (expanded) EXPANDED_ROTATION else 0f),
                    tint = subdued,
                )
            }
        }
        if (expanded) steps.forEach { StepRow(it) }
        if (running == null && steps.any { it.draftId != null }) {
            Text(
                stringResource(R.string.assistant_review_drafts),
                Modifier.clickable(role = Role.Button, onClick = onOpenDrafts).heightIn(min = 36.dp).padding(vertical = 6.dp),
                color = MiuixTheme.colorScheme.primary,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun StepRow(step: AssistantStep) {
    val stopped = step.summary == ASSISTANT_STOPPED
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            step.status == AssistantStepStatus.Running ->
                InfiniteProgressIndicator(color = colors.primary, size = 14.dp, strokeWidth = 2.dp, orbitingDotSize = 3.dp)

            step.status == AssistantStepStatus.Ok ->
                Icon(DamailIcons.Check, contentDescription = null, Modifier.size(14.dp), tint = colors.onSurfaceVariantSummary)

            else ->
                Icon(
                    DamailIcons.Close,
                    contentDescription = null,
                    Modifier.size(14.dp),
                    tint = if (stopped) colors.onSurfaceVariantSummary else colors.error,
                )
        }
        Text(
            step.label,
            Modifier.weight(1f, fill = false),
            color = colors.onSurface,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val summary = if (stopped) stringResource(R.string.assistant_stopped) else step.summary
        if (!summary.isNullOrBlank()) {
            Text(
                summary,
                Modifier.weight(1f, fill = false),
                color = colors.onSurfaceVariantSummary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val EXPANDED_ROTATION = 180f

private val BUBBLE_CORNER = 20.dp
private val BUBBLE_PADDING_H = 16.dp
private val BUBBLE_PADDING_V = 10.dp
private val BUBBLE_GAP = 48.dp
private const val BUBBLE_SHARE = 0.85f

private val ACTION_TARGET = 44.dp
private val ACTION_ICON = 20.dp

// (target - icon) / 2 plus the empty margin Material Symbols leave left of the glyph (120 of 960 units).
private val ACTION_INSET = 14.dp

private val DOT_SIZE = 9.dp
private const val DOT_ALPHA_LOW = 0.25f
private const val DOT_PULSE_MILLIS = 700
private const val TICK_MILLIS = 1000L

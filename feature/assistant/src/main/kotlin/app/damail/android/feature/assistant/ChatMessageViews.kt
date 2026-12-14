package app.damail.android.feature.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.ASSISTANT_STOPPED
import app.damail.android.core.model.AssistantContext
import app.damail.android.core.model.AssistantStep
import app.damail.android.core.model.AssistantStepStatus
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/** Everything a message row can do; one instance per screen so rows are skipped while it is unchanged. */
internal class ChatActions(
    val markdown: MarkdownStyle,
    val onOpenThread: (String) -> Unit,
    val onCitation: (Long) -> Unit,
    val onCopy: (String) -> Unit,
    val onRetry: () -> Unit,
    val onOpenOutbox: () -> Unit,
)

@Composable
internal fun ChatMessageRow(message: ChatMessage, isLast: Boolean, actions: ChatActions) {
    if (message.isUser) {
        UserBubble(message.message.content, message.message.context, actions.onOpenThread)
    } else {
        AssistantAnswer(message, isLast, actions)
    }
}

@Composable
private fun UserBubble(text: String, context: AssistantContext?, onOpenThread: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.primaryContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (context != null) {
                Row(
                    Modifier.clickable(role = Role.Button) { onOpenThread(context.threadId) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        DamailIcons.Mail,
                        contentDescription = null,
                        Modifier.size(16.dp),
                        tint = MiuixTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        context.subject.ifBlank { stringResource(R.string.assistant_no_subject) },
                        color = MiuixTheme.colorScheme.onPrimaryContainer,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(text, color = MiuixTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun AssistantAnswer(message: ChatMessage, isLast: Boolean, actions: ChatActions) {
    val m = message.message
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (m.steps.isNotEmpty()) ToolSteps(m.steps, actions.onOpenOutbox)
        if (m.content.isNotEmpty()) {
            AssistantMarkdown(m.content, message.streaming, actions.markdown, Modifier.fillMaxWidth())
        } else if (message.streaming && m.steps.none { it.status == AssistantStepStatus.Running }) {
            Thinking()
        }
        if (message.streaming) return@Column

        val failure = message.failure?.userMessage() ?: message.serverError
        if (failure != null) {
            FailureLine(failure, onRetry = if (isLast) actions.onRetry else null)
        } else if (message.stopped) {
            Text(stringResource(R.string.assistant_stopped), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
        }
        if (m.content.isNotEmpty()) {
            Citations(m.content, actions.onCitation)
            AnswerActions(m.content, canRegenerate = isLast && failure == null, actions)
        }
    }
}

@Composable
private fun Thinking() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 16.dp, strokeWidth = 2.dp, orbitingDotSize = 3.dp)
        Text(stringResource(R.string.assistant_thinking), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
    }
}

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Citations(content: String, onCitation: (Long) -> Unit) {
    val ids = remember(content) { citedMessageIds(content) }
    if (ids.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.forEach { id -> CitationChip(id, onCitation) }
    }
}

@Composable
private fun CitationChip(id: Long, onCitation: (Long) -> Unit) {
    val label = stringResource(R.string.assistant_open_email)
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .clickable(onClickLabel = label, role = Role.Button) { onCitation(id) }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(DamailIcons.Mail, contentDescription = null, Modifier.size(14.dp), tint = MiuixTheme.colorScheme.primary)
            Text("#$id", color = MiuixTheme.colorScheme.primary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun AnswerActions(content: String, canRegenerate: Boolean, actions: ChatActions) {
    Row {
        IconButton(onClick = { actions.onCopy(content) }) {
            Icon(
                DamailIcons.Copy,
                contentDescription = stringResource(CoreR.string.common_copy),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
        if (canRegenerate) {
            IconButton(onClick = actions.onRetry) {
                Icon(
                    DamailIcons.Refresh,
                    contentDescription = stringResource(R.string.assistant_regenerate),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        }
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

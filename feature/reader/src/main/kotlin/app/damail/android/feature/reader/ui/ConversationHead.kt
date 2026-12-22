package app.damail.android.feature.reader.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.ActionMenu
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.menuIcon
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.isOwn
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** What the summary at the top of a conversation can do. */
internal class SummaryActions(
    /** Shows summaries, on this and every other mail, until they are hidden. */
    val show: () -> Unit,
    val hide: () -> Unit,
    /** Has the server write one. */
    val analyze: () -> Unit,
    val copy: (String) -> Unit,
)

/**
 * The top of a conversation, as in Apple's Mail: how many messages there are, "Summarize" at the end of that line, and
 * the summary as plain text below it, above the first sender. The server usually has the summary already; then it is
 * simply there and the button is a ⋯ with what can be done about it. [shown] = false: the user hid summaries.
 */
@Composable
internal fun ConversationHead(
    messages: List<MessageDetail>,
    shown: Boolean,
    working: Boolean,
    actions: SummaryActions,
    modifier: Modifier = Modifier,
) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val summarized = remember(messages) { messages.filter { !it.insight?.summary.isNullOrBlank() } }
    val visible = shown && summarized.isNotEmpty()
    Column(modifier.fillMaxWidth().animateContentSize()) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = PageMargin), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.reader_message_count, messages.size, messages.size),
                Modifier.weight(1f),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = muted,
                maxLines = 1,
            )
            when {
                working ->
                    Row(
                        Modifier.padding(end = PageMargin),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        InfiniteProgressIndicator(size = 16.dp, color = muted)
                        Text(stringResource(R.string.reader_summarizing), fontSize = 15.sp, lineHeight = 20.sp, color = muted)
                    }

                visible -> SummaryMenu(summarized, actions)

                else ->
                    SummarizeButton {
                        actions.show()
                        if (summarized.isEmpty()) actions.analyze()
                    }
            }
        }
        if (visible) SummaryText(summarized, conversation = messages.size > 1)
    }
}

@Composable
private fun SummarizeButton(onClick: () -> Unit) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        // The label ends on the page margin, the area to touch goes on around it.
        Modifier
            .padding(end = PageMargin - TouchMargin)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = TouchMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(DamailIcons.Sparkle, contentDescription = null, tint = muted, modifier = Modifier.size(17.dp))
        Text(
            stringResource(R.string.reader_summarize),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = muted,
        )
    }
}

@Composable
private fun SummaryMenu(summarized: List<MessageDetail>, actions: SummaryActions) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(end = PageMargin - TouchMargin)) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { open = true },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).background(softFill(), CircleShape), contentAlignment = Alignment.Center) {
                Icon(
                    DamailIcons.More,
                    contentDescription = stringResource(R.string.reader_summary_menu),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        ActionMenu(
            show = open,
            items =
            listOf(
                DropdownItem(
                    text = stringResource(UiR.string.common_copy),
                    icon = menuIcon(DamailIcons.Copy),
                    onClick = { actions.copy(summaryText(summarized)) },
                ),
                DropdownItem(
                    text = stringResource(R.string.reader_summarize_again),
                    icon = menuIcon(DamailIcons.Refresh),
                    onClick = actions.analyze,
                ),
                DropdownItem(
                    text = stringResource(R.string.reader_hide_summary),
                    icon = menuIcon(DamailIcons.Close),
                    onClick = actions.hide,
                ),
            ),
            onDismiss = { open = false },
        )
    }
}

/** One message: its summary. A conversation: who wrote what, a line or two each. A tap opens what had to be cut. */
@Composable
private fun SummaryText(summarized: List<MessageDetail>, conversation: Boolean) {
    var open by rememberSaveable(summarized.first().threadId) { mutableStateOf(false) }
    val cut = remember { mutableStateOf(false) }
    val lines = if (open) summarized else summarized.takeLast(CLOSED_MESSAGES)
    val more = open || cut.value || lines.size < summarized.size
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (more) Modifier.clickable { open = !open } else Modifier)
            .padding(start = PageMargin, end = PageMargin, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        lines.forEach { message ->
            val sender = senderName(message)
            val summary = message.insight?.summary.orEmpty().trim()
            Text(
                if (conversation) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(sender) }
                        append("  ")
                        append(summary)
                    }
                } else {
                    buildAnnotatedString { append(summary) }
                },
                fontSize = 17.sp,
                lineHeight = 23.sp,
                maxLines = if (open) {
                    Int.MAX_VALUE
                } else if (conversation) {
                    CLOSED_LINES_EACH
                } else {
                    CLOSED_LINES
                },
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!open && it.hasVisualOverflow) cut.value = true },
            )
        }
    }
}

/** The summaries as text for the clipboard; in a conversation each with its sender. */
internal fun summaryText(summarized: List<MessageDetail>): String = if (summarized.size == 1) {
    summarized.first().insight?.summary.orEmpty().trim()
} else {
    summarized.joinToString("\n") { m ->
        val who = m.from.name?.takeIf(String::isNotBlank) ?: m.from.address.orEmpty()
        "$who: ${m.insight?.summary.orEmpty().trim()}"
    }
}

/** The message a new summary is asked for: the newest one that came in, else the newest. */
internal fun summaryTarget(messages: List<MessageDetail>): MessageDetail? = messages.lastOrNull { !it.isOwn } ?: messages.lastOrNull()

private val TouchMargin = 8.dp
private const val CLOSED_LINES = 6
private const val CLOSED_LINES_EACH = 2
private const val CLOSED_MESSAGES = 3

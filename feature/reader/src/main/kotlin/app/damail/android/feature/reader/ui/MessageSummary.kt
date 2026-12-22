package app.damail.android.feature.reader.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.ActionMenu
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

/** What can be done with the summary of a message. */
internal class SummaryActions(
    /** Shows or hides summaries, on this and every other mail. */
    val show: (Boolean) -> Unit,
    /** Has the server write one. */
    val analyze: () -> Unit,
    val copy: (String) -> Unit,
)

/**
 * The summary of one message, in the block under its subject and shaped like the things to do below it: a small icon,
 * then the text, a ⋯ at the end with what can be done about it. Without one, or while summaries are hidden
 * ([shown] = false), the line is the "Summarize" button. Nothing for a mail of one's own that has none.
 */
@Composable
internal fun MessageSummary(
    message: MessageDetail,
    shown: Boolean,
    working: Boolean,
    actions: SummaryActions,
    modifier: Modifier = Modifier,
) {
    val summary = message.insight?.summary?.trim().orEmpty()
    when {
        shown && summary.isNotEmpty() ->
            Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LineIcon(DamailIcons.Sparkle, stringResource(R.string.reader_ai_summary))
                SummaryText(summary, message.id, Modifier.weight(1f))
                if (working) {
                    Box(Modifier.size(MenuSize, LineHeight), contentAlignment = Alignment.Center) { Spinner() }
                } else {
                    SummaryMenu(summary, actions)
                }
            }

        working ->
            Row(modifier.height(ButtonHeight), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Spinner()
                SummarizeLabel(stringResource(R.string.reader_summarizing))
            }

        summary.isNotEmpty() || !message.isOwn ->
            Row(
                // The icon stays in line with the text above and below, the area to touch goes on around it.
                modifier
                    .height(ButtonHeight)
                    .requiredHeight(44.dp)
                    .offset(x = -TouchMargin)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        actions.show(true)
                        if (summary.isEmpty()) actions.analyze()
                    }.padding(horizontal = TouchMargin),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Icon(
                    DamailIcons.Sparkle,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(IconSize),
                )
                SummarizeLabel(stringResource(R.string.reader_summarize))
            }
    }
}

@Composable
private fun SummarizeLabel(text: String) = Text(
    text,
    fontSize = 15.sp,
    lineHeight = 21.sp,
    fontWeight = FontWeight.Medium,
    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
)

@Composable
private fun Spinner() = InfiniteProgressIndicator(size = IconSize, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)

/** A tap opens what had to be cut. */
@Composable
private fun SummaryText(summary: String, messageId: Long, modifier: Modifier) {
    var open by rememberSaveable(messageId) { mutableStateOf(false) }
    var cut by remember(messageId) { mutableStateOf(false) }
    Text(
        summary,
        modifier
            .animateContentSize()
            .then(if (cut || open) Modifier.clickable { open = !open } else Modifier),
        fontSize = 15.sp,
        lineHeight = 21.sp,
        maxLines = if (open) Int.MAX_VALUE else CLOSED_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { cut = it.hasVisualOverflow },
    )
}

@Composable
private fun SummaryMenu(summary: String, actions: SummaryActions) {
    var open by remember { mutableStateOf(false) }
    // As high as one line of the text, so the line does not grow; the area to touch reaches beyond it.
    Box(Modifier.size(MenuSize, LineHeight), contentAlignment = Alignment.Center) {
        Box(
            Modifier.requiredSize(44.dp).clip(CircleShape).clickable(role = Role.Button) { open = true },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(MenuSize).background(softFill(), CircleShape), contentAlignment = Alignment.Center) {
                Icon(
                    DamailIcons.More,
                    contentDescription = stringResource(R.string.reader_summary_menu),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(16.dp),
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
                    onClick = { actions.copy(summary) },
                ),
                DropdownItem(
                    text = stringResource(R.string.reader_summarize_again),
                    icon = menuIcon(DamailIcons.Refresh),
                    onClick = actions.analyze,
                ),
                DropdownItem(
                    text = stringResource(R.string.reader_hide_summary),
                    icon = menuIcon(DamailIcons.Close),
                    onClick = { actions.show(false) },
                ),
            ),
            onDismiss = { open = false },
        )
    }
}

private val IconSize = 17.dp
private val LineHeight = 21.dp
private val MenuSize = 24.dp
private val ButtonHeight = 26.dp
private val TouchMargin = 10.dp
private const val CLOSED_LINES = 6

package app.damail.android.feature.outbox

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.model.DraftSummary
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.RowChevron
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.StatusColors
import app.damail.android.core.ui.util.Dates
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.damail.android.core.ui.R as CoreR

/** All texts a row needs, resolved once by the list so rows do not read composition locals. */
internal data class OutboxLabels(
    val review: String,
    val reject: String,
    val undo: String,
    val cancelSchedule: String,
    val retry: String,
    val delete: String,
    val queued: String,
    val scheduled: String,
    val sending: String,
    val noRecipients: String,
    val noSubject: String,
    private val sources: Map<String, String>,
) {
    fun source(key: String): String = sources[key] ?: key
}

@Composable
internal fun rememberOutboxLabels(): OutboxLabels {
    val sources = mapOf(
        "web" to stringResource(R.string.outbox_source_web),
        "api" to stringResource(R.string.outbox_source_api),
        "mcp" to stringResource(R.string.outbox_source_mcp),
        "rule" to stringResource(R.string.outbox_source_rule),
        "assistant" to stringResource(R.string.outbox_source_assistant),
    )
    val labels = OutboxLabels(
        review = stringResource(R.string.outbox_review),
        reject = stringResource(R.string.outbox_reject),
        undo = stringResource(R.string.outbox_undo),
        cancelSchedule = stringResource(R.string.outbox_cancel_schedule),
        retry = stringResource(CoreR.string.common_retry),
        delete = stringResource(CoreR.string.common_delete),
        queued = stringResource(R.string.outbox_state_queued),
        scheduled = stringResource(R.string.outbox_state_scheduled),
        sending = stringResource(R.string.outbox_state_sending),
        noRecipients = stringResource(R.string.outbox_no_recipients),
        noSubject = stringResource(R.string.outbox_no_subject),
        sources = sources,
    )
    // The same object while the texts are the same: rows are compared by it and would all recompose on every refresh.
    return remember(labels) { labels }
}

/** What the user can do with a mail without opening it. */
internal class RowCallbacks(
    val open: (Long) -> Unit,
    val onReject: (Long) -> Unit,
    val onCancel: (Long) -> Unit,
    val onRetry: (Long) -> Unit,
    val onDelete: (Long) -> Unit,
)

/** Same columns as a row of the thread list: state slot, avatar, text, hairline from the text to the edge. */
private val SlotWidth = 28.dp
private val AvatarSize = 44.dp
private val AvatarGap = 12.dp
private val TextStart = SlotWidth + AvatarSize + AvatarGap

/**
 * One mail of the outbox, laid out like the thread list: who it goes to, date, subject, two lines of text, and a small
 * line with its state, mailbox and source. A tap opens it; the one action its state calls for is a pill at the end, the
 * destructive one is behind the row (swipe or long press).
 */
@Composable
internal fun DraftRow(
    row: OutboxRow,
    labels: OutboxLabels,
    busy: Boolean,
    last: Boolean,
    actionsOpen: Boolean,
    onActionsOpen: (Boolean) -> Unit,
    calls: RowCallbacks,
) {
    val hidden = hiddenActions(row, labels, busy, calls)
    SwipeActions(hidden, open = actionsOpen, onOpenChange = onActionsOpen) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = labels.review.takeIf { row.state == RowState.Pending },
                    onLongClick = if (hidden.isEmpty()) null else ({ onActionsOpen(true) }),
                    onClick = { if (actionsOpen) onActionsOpen(false) else calls.open(row.id) },
                ).semantics {
                    customActions = hidden.map { action ->
                        CustomAccessibilityAction(action.label) {
                            action.onClick()
                            true
                        }
                    }
                }.rowDivider(visible = !last && !actionsOpen, start = TextStart, end = 0.dp)
                .padding(vertical = 11.dp),
        ) {
            Box(Modifier.width(SlotWidth).heightIn(min = AvatarSize), contentAlignment = Alignment.Center) { StateMark(row.state, busy) }
            val first = remember(row.draft) { row.draft.recipients.firstOrNull() }
            SenderAvatar(first?.name, first?.address ?: row.draft.accountEmail, size = AvatarSize)
            Column(Modifier.weight(1f).padding(start = AvatarGap, end = 12.dp)) {
                TopLine(row, labels)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Details(row, labels, Modifier.weight(1f).padding(end = 4.dp))
                    MainAction(row, labels, busy, calls)
                }
            }
        }
    }
}

/** Waiting for the user, on its way, or stuck: a dot in the column where the thread list has its unread dot. */
@Composable
private fun StateMark(state: RowState, busy: Boolean) {
    if (busy) {
        InfiniteProgressIndicator(size = 16.dp, color = MiuixTheme.colorScheme.primary)
        return
    }
    val color = stateColor(state)
    if (color != Color.Unspecified) Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

@Composable
private fun stateColor(state: RowState): Color = when (state) {
    RowState.Pending -> StatusColors.warning
    RowState.Queued, RowState.Scheduled, RowState.Sending -> MiuixTheme.colorScheme.primary
    RowState.Failed -> MiuixTheme.colorScheme.error
    RowState.Draft, RowState.Rejected, RowState.Sent -> Color.Unspecified
}

@Composable
private fun TopLine(row: OutboxRow, labels: OutboxLabels) {
    val d = row.draft
    val recipients = remember(d) { recipientsLine(d, labels.noRecipients) }
    val date = remember(d.sentAt, d.sendAt, d.updatedAt, row.state) {
        Dates.short(
            when (row.state) {
                RowState.Sent -> d.sentAt ?: d.updatedAt
                RowState.Scheduled -> d.sendAt
                else -> d.updatedAt
            },
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            recipients,
            modifier = Modifier.weight(1f),
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            date,
            modifier = Modifier.padding(start = 8.dp),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        RowChevron()
    }
}

@Composable
private fun Details(row: OutboxRow, labels: OutboxLabels, modifier: Modifier) {
    val d = row.draft
    val colors = MiuixTheme.colorScheme
    val preview = remember(d.note, d.snippet) { OutboxGroups.preview(d) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Line(d.subject.ifBlank { labels.noSubject }, modifier = Modifier.weight(1f, fill = false))
            if (d.attachmentCount > 0) Icon(DamailIcons.Attach, null, Modifier.size(15.dp), tint = colors.onSurfaceVariantSummary)
        }
        preview?.let { Line(it, color = colors.onSurfaceVariantSummary, maxLines = 2) }
        d.error?.takeIf { it.isNotBlank() }?.let {
            Line(it, color = if (row.state == RowState.Sent) colors.onSurfaceVariantSummary else colors.error, maxLines = 3, small = true)
        }
        val state = stateLabel(row, labels)
        val stateColor = stateColor(row.state).takeOrElse { colors.onSurfaceVariantSummary }
        val origin = "${d.fromAddress ?: d.accountEmail} · ${labels.source(d.source)}"
        val line = remember(state, stateColor, origin) {
            buildAnnotatedString {
                if (state != null) {
                    withStyle(SpanStyle(stateColor, fontWeight = FontWeight.Medium)) { append(state) }
                    append(" · ")
                }
                append(origin)
            }
        }
        Text(
            line,
            modifier = Modifier.padding(top = 2.dp),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = colors.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Line(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, maxLines: Int = 1, small: Boolean = false) {
    Text(
        text,
        modifier = modifier,
        fontSize = if (small) 13.sp else 15.sp,
        lineHeight = if (small) 18.sp else 20.sp,
        color = color.takeOrElse { MiuixTheme.colorScheme.onSurface },
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Only what the heading of the section does not already say. */
@Composable
private fun stateLabel(row: OutboxRow, labels: OutboxLabels): String? = when (row.state) {
    RowState.Queued -> labels.queued
    RowState.Scheduled -> remember(row.draft.sendAt) { "${labels.scheduled} ${dayAndTime(row.draft.sendAt)}" }
    RowState.Sending -> labels.sending
    else -> null
}

private fun dayAndTime(iso: String?): String {
    val at = Dates.parse(iso) ?: return ""
    val locale = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd Hm"), locale).format(at)
}

/** The next step of a mail as a pill at the end of the row; the words say what happens, so it needs no icon. */
@Composable
private fun MainAction(row: OutboxRow, labels: OutboxLabels, busy: Boolean, calls: RowCallbacks) {
    val (text, action) = when (row.state) {
        RowState.Pending -> labels.review to calls.open
        RowState.Queued -> labels.undo to calls.onCancel
        RowState.Scheduled -> labels.cancelSchedule to calls.onCancel
        RowState.Failed -> labels.retry to calls.onRetry
        else -> return
    }
    Box(
        Modifier
            .clickable(enabled = !busy, interactionSource = null, indication = null, role = Role.Button) { action(row.id) }
            .heightIn(min = 48.dp)
            .padding(start = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            modifier = Modifier
                .alpha(if (busy) 0.4f else 1f)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.13f))
                .padding(horizontal = 13.dp, vertical = 6.dp),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

/** Behind the row: reject or delete, nothing while the server is working on the mail. */
@Composable
private fun hiddenActions(row: OutboxRow, labels: OutboxLabels, busy: Boolean, calls: RowCallbacks): List<SwipeAction> {
    if (busy) return emptyList()
    val red = MiuixTheme.colorScheme.error
    return when (row.state) {
        RowState.Queued, RowState.Scheduled, RowState.Sending -> emptyList()
        RowState.Pending -> listOf(SwipeAction(DamailIcons.Close, labels.reject, red) { calls.onReject(row.id) })
        else -> listOf(SwipeAction(DamailIcons.Delete, labels.delete, red) { calls.onDelete(row.id) })
    }
}

private val DraftSummary.recipients: List<Address> get() = to + cc + bcc

private fun recipientsLine(draft: DraftSummary, empty: String): String {
    fun name(a: Address) = a.name?.takeIf { it.isNotBlank() } ?: a.address.orEmpty()
    return draft.recipients.joinToString(", ", transform = ::name).ifBlank { empty }
}

/** Heading of a group of rows. */
@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = PageMargin, end = PageMargin, top = 18.dp, bottom = 4.dp),
        fontSize = 20.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.Bold,
    )
}

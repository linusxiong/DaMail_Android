package app.damail.android.feature.outbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.Address
import app.damail.android.core.model.DraftSummary
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/** All texts a row needs, resolved once by the list so rows do not read composition locals. */
internal class OutboxLabels(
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
    return OutboxLabels(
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
}

@Composable
internal fun DraftRow(
    row: OutboxRow,
    labels: OutboxLabels,
    busy: Boolean,
    open: (Long) -> Unit,
    onReject: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val d = row.draft
    val recipients = remember(d) { recipientsLine(d, labels.noRecipients) }
    val first = remember(d) { (d.to + d.cc + d.bcc).firstOrNull() }
    val note = remember(d.note) { OutboxGroups.displayNote(d.note) }
    val time = remember(d.sentAt, d.sendAt, d.updatedAt, row.state) {
        Dates.short(
            if (row.state ==
                RowState.Sent
            ) {
                d.sentAt ?: d.updatedAt
            } else if (row.state == RowState.Scheduled) {
                d.sendAt
            } else {
                d.updatedAt
            },
        )
    }
    Card(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth(), insideMargin = PaddingValues(16.dp), onClick = {
        open(d.id)
    }) {
        Row(verticalAlignment = Alignment.Top) {
            SenderAvatar(first?.name, first?.address ?: d.accountEmail, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${d.fromAddress ?: d.accountEmail} → $recipients",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    d.subject.ifBlank {
                        labels.noSubject
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = note ?: d.snippet.takeIf { it.isNotBlank() }
                if (detail != null) {
                    Text(
                        detail,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                d.error?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        color = if (row.state ==
                            RowState.Sent
                        ) {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        } else {
                            MiuixTheme.colorScheme.error
                        },
                        fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(time, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = MiuixTheme.textStyles.footnote1.fontSize)
                Badge(labels.source(d.source))
                when (row.state) {
                    RowState.Queued -> Badge(labels.queued)
                    RowState.Scheduled -> Badge(labels.scheduled)
                    RowState.Sending -> Badge(labels.sending)
                    else -> Unit
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
        Actions(row, labels, busy, open, onReject, onCancel, onRetry, onDelete)
    }
}

@Composable
private fun Actions(
    row: OutboxRow,
    labels: OutboxLabels,
    busy: Boolean,
    open: (Long) -> Unit,
    onReject: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val id = row.id
    if (row.state == RowState.Sending) return
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (row.state) {
            RowState.Pending -> {
                TextButton(text = labels.reject, onClick = { onReject(id) }, enabled = !busy)
                Spacer(Modifier.width(8.dp))
                TextButton(text = labels.review, onClick = { open(id) }, enabled = !busy, colors = ButtonDefaults.textButtonColorsPrimary())
            }

            RowState.Queued -> TextButton(text = labels.undo, onClick = { onCancel(id) }, enabled = !busy)

            RowState.Scheduled -> TextButton(text = labels.cancelSchedule, onClick = { onCancel(id) }, enabled = !busy)

            RowState.Failed -> {
                DeleteButton(labels, busy) { onDelete(id) }
                Spacer(Modifier.width(8.dp))
                TextButton(text = labels.retry, onClick = {
                    onRetry(id)
                }, enabled = !busy, colors = ButtonDefaults.textButtonColorsPrimary())
            }

            else -> DeleteButton(labels, busy) { onDelete(id) }
        }
    }
}

@Composable
private fun DeleteButton(labels: OutboxLabels, busy: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = !busy) { Icon(DamailIcons.Delete, labels.delete) }
}

@Composable
private fun Badge(text: String) {
    Text(
        text,
        fontSize = MiuixTheme.textStyles.footnote2.fontSize,
        color = MiuixTheme.colorScheme.onSecondaryContainer,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

private fun recipientsLine(draft: DraftSummary, empty: String): String {
    fun name(a: Address) = a.name?.takeIf { it.isNotBlank() } ?: a.address.orEmpty()
    return (draft.to + draft.cc + draft.bcc).joinToString(", ", transform = ::name).ifBlank { empty }
}

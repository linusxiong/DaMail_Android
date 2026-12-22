package app.damail.android.feature.home.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.ReportBill
import app.damail.android.core.model.ReportItem
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.home.R
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate

private val AvatarSize = 36.dp
private val AvatarGap = 12.dp
private val UnreadDot = 8.dp

/** Mail in a card, the way the thread list shows it: unread dot in the margin, avatar, sender and date, subject. */
@Composable
internal fun ThreadRows(threads: List<ThreadSummary>, empty: String, onOpen: (Route) -> Unit) {
    if (threads.isEmpty()) {
        EmptyRow(empty)
        return
    }
    val noSubject = stringResource(R.string.home_no_subject)
    val unreadLabel = stringResource(R.string.home_unread)
    val dot = MiuixTheme.colorScheme.primary
    threads.forEachIndexed { index, thread ->
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onOpen(Route.Thread(thread.threadId)) }
                .then(if (thread.unread) Modifier.semantics { stateDescription = unreadLabel } else Modifier)
                .rowDivider(index < threads.lastIndex, start = GroupDefaults.Inset + AvatarSize + AvatarGap)
                .drawBehind {
                    if (thread.unread) {
                        val x = GroupDefaults.Inset.toPx() / 2
                        drawCircle(
                            dot,
                            UnreadDot.toPx() / 2,
                            Offset(if (layoutDirection == LayoutDirection.Ltr) x else size.width - x, size.height / 2),
                        )
                    }
                }.padding(horizontal = GroupDefaults.Inset, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SenderAvatar(thread.from.name, thread.from.address, size = AvatarSize)
            Column(Modifier.weight(1f).padding(start = AvatarGap)) {
                MailTitleLine(
                    thread.from.name?.takeIf { it.isNotBlank() } ?: thread.from.address.orEmpty(),
                    Dates.short(thread.lastDate),
                )
                SubjectLine(thread.subject.ifBlank { noSubject })
            }
        }
    }
}

/** Mail listed in a report: sender and date, subject, the AI summary. */
@Composable
internal fun ReportItemRows(items: List<ReportItem>, empty: String, inset: Dp, onOpen: (Route) -> Unit) {
    if (items.isEmpty()) {
        EmptyRow(empty, inset)
        return
    }
    val noSubject = stringResource(R.string.home_no_subject)
    items.forEachIndexed { index, item ->
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onOpen(Route.Thread(item.threadId)) }
                .rowDivider(index < items.lastIndex, start = inset, end = inset)
                .padding(horizontal = inset, vertical = 11.dp),
        ) {
            MailTitleLine(item.from, Dates.short(item.date))
            SubjectLine(item.subject.ifBlank { noSubject })
            if (!item.summary.isNullOrBlank()) {
                Text(
                    item.summary.orEmpty(),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Bills: subject and sender on the left, amount and due date on the right. */
@Composable
internal fun BillRows(bills: List<ReportBill>, today: LocalDate, onOpen: (Route) -> Unit, inset: Dp = GroupDefaults.Inset) {
    val noSubject = stringResource(R.string.home_no_subject)
    val colors = MiuixTheme.colorScheme
    bills.forEachIndexed { index, bill ->
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onOpen(Route.Thread(bill.threadId)) }
                .rowDivider(index < bills.lastIndex, start = inset, end = inset)
                .padding(horizontal = inset, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    bill.subject.ifBlank { noSubject },
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    bill.from,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                bill.amount?.let { Text(it, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                bill.dueDate?.let { due ->
                    Text(
                        stringResource(R.string.home_due_on, shortDay(due)),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = if (isSoon(due, today)) colors.error else colors.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MailTitleLine(sender: String, date: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            sender,
            Modifier.weight(1f),
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        RowDate(date)
    }
}

@Composable
private fun SubjectLine(subject: String) {
    Text(subject, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

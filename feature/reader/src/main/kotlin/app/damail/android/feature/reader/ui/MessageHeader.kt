package app.damail.android.feature.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** Who a message is from, as shown everywhere: name, else address. */
@Composable
internal fun senderName(message: MessageDetail): String =
    message.from.name?.takeIf { it.isNotBlank() } ?: message.from.address?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.reader_unknown_sender)

private fun Address.label(): String = name?.takeIf { it.isNotBlank() } ?: address.orEmpty()

/**
 * Avatar, sender and date, and below them the recipients (open) or one line of the text (folded). A tap folds the
 * message in a conversation and shows the details of a single one; a long press opens the action panel, as does the ⋯ a
 * conversation needs to reach any of its messages.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageHeader(message: MessageDetail, expanded: Boolean, foldable: Boolean, onFold: () -> Unit, screen: ScreenActions) {
    var details by rememberSaveable(message.id) { mutableStateOf(false) }
    val toggleDetails = { details = !details }
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val date = remember(message.date) { Dates.short(message.date) }
    val menu = foldable && expanded
    Column(Modifier.fillMaxWidth().rowDivider(visible = expanded, start = PageMargin, end = 0.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = stringResource(
                        when {
                            !foldable -> if (details) R.string.reader_hide_details else R.string.reader_show_details
                            expanded -> R.string.reader_collapse
                            else -> R.string.reader_expand
                        },
                    ),
                    onLongClickLabel = stringResource(UiR.string.common_more),
                    onLongClick = { screen.showPanel(message) },
                    onClick = if (foldable) onFold else toggleDetails,
                ).padding(start = PageMargin, end = if (menu) 4.dp else PageMargin, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SenderAvatar(message.from.name, message.from.address, size = 40.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The name has the line to itself except for the date: it is cut only when it really is that long.
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        if (!message.seen) {
                            Box(Modifier.padding(end = 6.dp).size(9.dp).clip(CircleShape).background(MiuixTheme.colorScheme.primary))
                        }
                        Text(
                            senderName(message),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp,
                            lineHeight = 22.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        date,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        color = muted,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Row(Modifier.heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (expanded) {
                            RecipientSummary(message, details, toggleDetails)
                        } else {
                            Text(
                                remember(message.text, message.html) { snippetOf(message.text, message.html) },
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = muted,
                            )
                        }
                    }
                    StatusIcons(message)
                }
            }
            if (menu) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { screen.showPanel(message) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        DamailIcons.More,
                        contentDescription = stringResource(UiR.string.common_more),
                        tint = muted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        if (expanded) {
            AnimatedVisibility(
                details,
                enter = expandVertically(expandFrom = Alignment.Top),
                exit = shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                Details(message, screen)
            }
        }
    }
}

/** Attachment, flag, reminder: small and quiet, under the date. */
@Composable
private fun StatusIcons(message: MessageDetail) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val files = remember(message.attachments) { message.attachments.any { !it.inline } }
    val followUp = message.followUp?.status?.takeIf { it == FollowUpStatus.Open || it == FollowUpStatus.Due }
    if (!files && !message.flagged && followUp == null) return
    Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (followUp != null) {
            val due = followUp == FollowUpStatus.Due
            Icon(
                DamailIcons.Notifications,
                contentDescription = stringResource(if (due) R.string.reader_followup_overdue else R.string.reader_followup_active),
                tint = if (due) MiuixTheme.colorScheme.error else muted,
                modifier = Modifier.size(17.dp),
            )
        }
        if (files) {
            Icon(
                DamailIcons.Attach,
                contentDescription = stringResource(R.string.reader_has_attachments),
                tint = muted,
                modifier = Modifier.size(17.dp),
            )
        }
        if (message.flagged) {
            Icon(
                DamailIcons.FlagFilled,
                contentDescription = stringResource(R.string.reader_flagged),
                tint = AppleColors.Flag,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

/** "To: Alice, Bob +2 ›" */
@Composable
private fun RecipientSummary(message: MessageDetail, open: Boolean, onToggle: () -> Unit) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val names =
        remember(message.to) {
            message.to.take(SUMMARY_RECIPIENTS).joinToString(", ") { it.label() } +
                if (message.to.size > SUMMARY_RECIPIENTS) " +${message.to.size - SUMMARY_RECIPIENTS}" else ""
        }
    Row(Modifier.clickable(role = Role.Button, onClick = onToggle).heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.reader_to) + names.ifBlank { "—" },
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            DamailIcons.ChevronRight,
            contentDescription = stringResource(if (open) R.string.reader_hide_details else R.string.reader_show_details),
            tint = muted,
            modifier = Modifier.size(18.dp).rotate(if (open) QUARTER_TURN else 0f),
        )
    }
}

private const val SUMMARY_RECIPIENTS = 2
private const val QUARTER_TURN = 90f

/** Every address (tap for the contact sheet), the mailbox and folder, the full time. */
@Composable
private fun Details(message: MessageDetail, screen: ScreenActions) {
    Column(
        Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = 2.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AddressRow(stringResource(R.string.reader_from_label), listOf(Address(message.from.name, message.from.address)), screen)
        AddressRow(stringResource(R.string.reader_to_label), message.to, screen)
        AddressRow(stringResource(R.string.reader_cc_label), message.cc, screen)
        DetailRow(stringResource(R.string.reader_mailbox)) {
            DetailText("${message.accountEmail} · ${folderName(message.folder, message.folderSpecialUse, message.folder)}")
        }
        DetailRow(stringResource(R.string.reader_date)) { DetailText(remember(message.date) { Dates.full(message.date) }) }
    }
}

@Composable
private fun DetailRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            label,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.widthIn(min = 64.dp).padding(vertical = 5.dp),
        )
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun DetailText(text: String) = Text(text, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 5.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddressRow(label: String, addresses: List<Address>, screen: ScreenActions) {
    if (addresses.isEmpty()) return
    DetailRow(label) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            addresses.forEach { address ->
                val full = !address.name.isNullOrBlank() && !address.address.isNullOrBlank()
                // The link color only where a tap does something.
                val clickable = !address.address.isNullOrBlank()
                Text(
                    if (full) "${address.name} <${address.address}>" else address.label(),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = if (clickable) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.clickable(enabled = clickable, role = Role.Button) {
                        screen.showAddress(address)
                    }.padding(vertical = 5.dp),
                )
            }
        }
    }
}

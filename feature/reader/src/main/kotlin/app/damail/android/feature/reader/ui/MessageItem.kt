package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.ThreadViewModel
import app.damail.android.feature.reader.inInbox
import app.damail.android.feature.reader.inJunk
import app.damail.android.feature.reader.inTrash
import app.damail.android.feature.reader.isOwn
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** Things a message needs the screen for: navigation, dialogs and sheets. One instance per screen. */
internal class ScreenActions(
    val openLink: (MessageDetail, String) -> Unit,
    val compose: (ComposeMode, Long) -> Unit,
    val requestImages: (MessageDetail) -> Unit,
    val showSource: (Long) -> Unit,
    val pickFolder: (MessageDetail) -> Unit,
    val editLabels: (MessageDetail) -> Unit,
    val showAddress: (Address) -> Unit,
    val confirmUnsubscribe: (MessageDetail) -> Unit,
    val pickFollowUp: (MessageDetail) -> Unit,
    val confirmPurge: (MessageDetail) -> Unit,
    val copy: (text: String, sensitive: Boolean) -> Unit,
)

private val Caution = Color(0xFFFA8C16)
private val Starred = Color(0xFFFAAD14)

/**
 * One message of the conversation: a one-line row when collapsed, header + facts + body +
 * attachments + reply buttons when expanded. Everything it shows is passed in, so an unchanged
 * message skips recomposition while its neighbours change.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MessageItem(
    message: MessageDetail,
    expanded: Boolean,
    imagesAllowed: Boolean,
    showOriginal: Boolean,
    translating: Boolean,
    translateCooldown: Boolean,
    reanalyzing: Boolean,
    downloading: Set<String>,
    vm: ThreadViewModel,
    screen: ScreenActions,
    modifier: Modifier = Modifier,
) {
    var details by rememberSaveable(message.id) { mutableStateOf(false) }
    // The translation currently on screen: null when there is none or the original was asked for.
    val translation = message.translation?.takeIf { !showOriginal }
    val showingTranslation = translation != null
    Column(modifier.fillMaxWidth()) {
        Header(message, expanded, details, { details = !details }, translating, translateCooldown, showingTranslation, vm, screen)
        if (expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.truncated) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(DamailIcons.Warning, contentDescription = null, tint = Caution, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.reader_truncated), fontSize = 13.sp, color = Caution)
                    }
                }
                Labels(message, screen)
                message.security?.let { SecurityBanner(it) }
                message.insight?.let { insight ->
                    val actions =
                        remember(message.id, vm, screen) {
                            InsightActions(
                                copy = { screen.copy(it, true) },
                                reanalyze = { vm.reanalyze(message.id) },
                                dismissNeedsReply = { vm.setReplyDismissed(message.id, true) },
                                restoreNeedsReply = { vm.setReplyDismissed(message.id, false) },
                            )
                        }
                    InsightCard(insight, reanalyzing, actions)
                }
                ActionRow(message, translating, translateCooldown, showingTranslation, vm, screen)
                if (translation != null) {
                    TranslationBar(
                        language = translation.language,
                        subject = translation.subject,
                        busy = translating || translateCooldown,
                        onOriginal = { vm.toggleOriginal(message.id) },
                        onRetranslate = { vm.translate(message.id, force = true) },
                    )
                }
                val onLink = remember(message.id, screen) { { url: String -> screen.openLink(message, url) } }
                MessageBody(
                    message = message,
                    html = if (translation != null) translation.html else message.html,
                    text = if (translation != null) translation.body else message.text,
                    imagesAllowed = imagesAllowed,
                    onShowImages = { screen.requestImages(message) },
                    onLink = onLink,
                )
                val files = remember(message.attachments) { message.attachments.filter { !it.inline } }
                if (files.isNotEmpty()) {
                    val actions =
                        remember(message.id, vm) {
                            AttachmentActions(
                                open = { vm.openAttachment(message.id, it) },
                                share = { vm.shareAttachment(message.id, it) },
                                save = { vm.saveAttachment(message.id, it) },
                            )
                        }
                    AttachmentList(message.id, files, downloading, actions)
                }
                ReplyButtons(message, screen)
            }
        }
        HorizontalDivider()
    }
}

private fun Address.label(): String = name?.takeIf { it.isNotBlank() } ?: address.orEmpty()

@Composable
private fun Header(
    message: MessageDetail,
    expanded: Boolean,
    details: Boolean,
    onToggleDetails: () -> Unit,
    translating: Boolean,
    translateCooldown: Boolean,
    showingTranslation: Boolean,
    vm: ThreadViewModel,
    screen: ScreenActions,
) {
    val unknown = stringResource(R.string.reader_unknown_sender)
    val name = message.from.name?.takeIf { it.isNotBlank() } ?: message.from.address ?: unknown
    val files = remember(message.attachments) { message.attachments.any { !it.inline } }
    val date = remember(message.date) { Dates.short(message.date) }
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { vm.toggleExpanded(message.id) }
            .padding(start = 16.dp, end = if (expanded) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SenderAvatar(message.from.name, message.from.address, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // The name has the whole line except for the small status icons (and, folded, the date): it
            // truncates only when the sender really is that long.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        name,
                        fontWeight = if (message.seen) FontWeight.Medium else FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!message.seen) Box(Modifier.size(8.dp).clip(CircleShape).background(MiuixTheme.colorScheme.primary))
                }
                if (message.flagged) {
                    Icon(
                        DamailIcons.StarFilled,
                        contentDescription = stringResource(R.string.reader_star),
                        tint = Starred,
                        modifier = Modifier.size(16.dp),
                    )
                }
                val followUp = message.followUp
                if (followUp != null && (followUp.status == FollowUpStatus.Open || followUp.status == FollowUpStatus.Due)) {
                    val due = followUp.status == FollowUpStatus.Due
                    Icon(
                        DamailIcons.Notifications,
                        contentDescription = stringResource(if (due) R.string.reader_followup_overdue else R.string.reader_followup_active),
                        tint = if (due) MiuixTheme.colorScheme.error else muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (files) {
                    Icon(
                        DamailIcons.Attach,
                        contentDescription = stringResource(R.string.reader_has_attachments),
                        tint = muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (!expanded) Text(date, fontSize = 12.sp, color = muted, maxLines = 1)
            }
            if (expanded) {
                Recipients(message, details, onToggleDetails, date, screen)
            } else {
                val snippet = remember(message.text, message.html) { snippetOf(message.text, message.html) }
                Text(
                    snippet,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = muted,
                )
            }
        }
        if (expanded) MessageMenu(message, translating, translateCooldown, showingTranslation, vm, screen)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Recipients(message: MessageDetail, details: Boolean, onToggle: () -> Unit, date: String, screen: ScreenActions) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val to = stringResource(R.string.reader_to)
    val cc = stringResource(R.string.reader_cc)
    if (!details) {
        val summary = remember(message.to) {
            message.to.take(SUMMARY_RECIPIENTS).joinToString(", ") { it.label() } +
                if (message.to.size > SUMMARY_RECIPIENTS) " +${message.to.size - SUMMARY_RECIPIENTS}" else ""
        }
        Row(Modifier.clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$to${summary.ifBlank { "—" }}",
                    fontSize = 12.sp,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    DamailIcons.ExpandMore,
                    contentDescription = stringResource(R.string.reader_show_details),
                    tint = muted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(date, fontSize = 12.sp, color = muted, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    } else {
        Column(Modifier.clickable(onClick = onToggle), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AddressLine("", listOf(Address(message.from.name, message.from.address)), screen)
            AddressLine(to, message.to, screen)
            if (message.cc.isNotEmpty()) AddressLine(cc, message.cc, screen)
            Text("${message.accountEmail} · ${message.folder}", fontSize = 12.sp, color = muted)
            Text(remember(message.date) { Dates.full(message.date) }, fontSize = 12.sp, color = muted)
            Icon(
                DamailIcons.ExpandLess,
                contentDescription = stringResource(R.string.reader_hide_details),
                tint = muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private const val SUMMARY_RECIPIENTS = 2

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddressLine(label: String, addresses: List<Address>, screen: ScreenActions) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (label.isNotEmpty()) Text(label, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        addresses.forEach { address ->
            val text = if (address.name.isNullOrBlank() ||
                address.address.isNullOrBlank()
            ) {
                address.label()
            } else {
                "${address.name} <${address.address}>"
            }
            Text(
                text,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier.clickable(enabled = !address.address.isNullOrBlank()) { screen.showAddress(address) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Labels(message: MessageDetail, screen: ScreenActions) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
        message.labels.forEach { label ->
            Tag(localizedName(label.names, label.name), namedColor(label.color, muted), onClick = { screen.editLabels(message) })
        }
        Tag(stringResource(R.string.reader_label_add), muted, icon = DamailIcons.Add, onClick = { screen.editLabels(message) })
    }
}

/**
 * The message's quick actions as one slim row of icons: translate (tinted while the translation is showing),
 * the follow-up bell for mail the user sent, and unsubscribe for mailing lists. What each does is in its description.
 */
@Composable
private fun ActionRow(
    message: MessageDetail,
    translating: Boolean,
    translateCooldown: Boolean,
    showingTranslation: Boolean,
    vm: ThreadViewModel,
    screen: ScreenActions,
) {
    val translation = message.translation
    // The icon's 10 dp of inner margin is pulled back so the glyph, not the hit target, lines up with the text.
    Row(Modifier.offset(x = -ActionInset), verticalAlignment = Alignment.CenterVertically) {
        ActionIcon(
            DamailIcons.Translate,
            stringResource(
                when {
                    translating -> R.string.reader_translating
                    translation == null -> R.string.reader_translate
                    showingTranslation -> R.string.reader_show_original
                    else -> R.string.reader_show_translation
                },
            ),
            onClick = { if (translation == null) vm.translate(message.id) else vm.toggleOriginal(message.id) },
            enabled = translation != null || !translateCooldown,
            busy = translating,
            tint = if (showingTranslation) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
        if (message.isOwn && message.messageId != null) {
            val actions =
                remember(message.id, vm, screen) {
                    FollowUpActions(
                        remindIn = { vm.remindIn(message.id, it) },
                        pickDate = { screen.pickFollowUp(message) },
                        stopWaiting = { vm.stopWaiting(message.id) },
                        clear = { vm.clearFollowUp(message.id) },
                    )
                }
            FollowUpControl(message.followUp, actions)
        }
        val unsubscribe = message.unsubscribe
        if (!message.isOwn && unsubscribe != null) {
            val done = unsubscribe.unsubscribed
            if (done != null && done.status != "failed") {
                Tag(
                    stringResource(
                        when (done.status) {
                            "unconfirmed" -> R.string.reader_unsub_unconfirmed
                            "opened" -> R.string.reader_unsub_opened
                            else -> R.string.reader_unsub_done
                        },
                    ),
                    if (done.status == "unconfirmed") Caution else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = ActionInset),
                    icon = DamailIcons.Check,
                )
            } else {
                ActionIcon(DamailIcons.Unsubscribe, stringResource(R.string.reader_unsubscribe), { screen.confirmUnsubscribe(message) })
            }
        }
    }
}

private val ActionInset = 10.dp

@Composable
private fun TranslationBar(language: String, subject: String, busy: Boolean, onOriginal: () -> Unit, onRetranslate: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            DamailIcons.Translate,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            stringResource(R.string.reader_translated_to, language) + subject.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        ActionIcon(
            DamailIcons.Refresh,
            stringResource(R.string.reader_retranslate),
            onRetranslate,
            enabled = !busy,
            size = 32.dp,
            glyph = 18.dp,
            modifier = Modifier.offset(x = 6.dp),
        )
    }
}

@Composable
private fun ReplyButtons(message: MessageDetail, screen: ScreenActions) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReplyButton(stringResource(R.string.reader_reply), DamailIcons.Reply, Modifier.weight(1f)) {
            screen.compose(ComposeMode.Reply, message.id)
        }
        if (message.to.size + message.cc.size > 1) {
            ReplyButton(stringResource(R.string.reader_reply_all), DamailIcons.ReplyAll, Modifier.weight(1f)) {
                screen.compose(ComposeMode.ReplyAll, message.id)
            }
        }
        ReplyButton(stringResource(R.string.reader_forward), DamailIcons.Forward, Modifier.weight(1f)) {
            screen.compose(ComposeMode.Forward, message.id)
        }
    }
}

@Composable
private fun ReplyButton(text: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        minWidth = 0.dp,
        minHeight = 40.dp,
        cornerRadius = 12.dp,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The per-message overflow menu. */
@Composable
private fun MessageMenu(
    message: MessageDetail,
    translating: Boolean,
    translateCooldown: Boolean,
    showingTranslation: Boolean,
    vm: ThreadViewModel,
    screen: ScreenActions,
) {
    val readLabel = stringResource(if (message.seen) R.string.reader_mark_unread else R.string.reader_mark_read)
    val starLabel = stringResource(if (message.flagged) R.string.reader_unstar else R.string.reader_star)
    val translateLabel =
        stringResource(
            when {
                message.translation == null -> R.string.reader_translate
                showingTranslation -> R.string.reader_show_original
                else -> R.string.reader_show_translation
            },
        )
    val moveLabel = stringResource(R.string.reader_move_to)
    val archiveLabel = stringResource(R.string.reader_archive)
    val junkLabel = stringResource(if (message.inJunk) R.string.reader_not_junk else R.string.reader_junk)
    val deleteLabel = stringResource(if (message.inTrash) R.string.reader_delete_forever else R.string.reader_delete)
    val sourceLabel = stringResource(R.string.reader_view_source)
    val entries =
        listOf(
            DropdownEntry(
                listOf(
                    menuItem(readLabel, if (message.seen) DamailIcons.MarkUnread else DamailIcons.MarkRead) {
                        vm.setRead(message.id, !message.seen)
                    },
                    menuItem(starLabel, DamailIcons.Star) { vm.setStarred(message.id, !message.flagged) },
                    menuItem(
                        translateLabel,
                        DamailIcons.Translate,
                        enabled =
                        !translating && (message.translation != null || !translateCooldown),
                    ) {
                        if (message.translation == null) vm.translate(message.id) else vm.toggleOriginal(message.id)
                    },
                ),
            ),
            DropdownEntry(
                buildList {
                    add(menuItem(moveLabel, DamailIcons.Folder) { screen.pickFolder(message) })
                    if (message.inInbox) add(menuItem(archiveLabel, DamailIcons.Archive) { vm.archiveMessage(message.id) })
                    add(
                        menuItem(junkLabel, if (message.inJunk) DamailIcons.MoveToInbox else DamailIcons.Junk) {
                            if (message.inJunk) vm.notJunkMessage(message.id) else vm.junkMessage(message.id)
                        },
                    )
                    add(
                        menuItem(deleteLabel, DamailIcons.Delete) {
                            if (message.inTrash) screen.confirmPurge(message) else vm.trashMessage(message.id)
                        },
                    )
                },
            ),
            DropdownEntry(listOf(menuItem(sourceLabel, DamailIcons.Code) { screen.showSource(message.id) })),
        )
    OverlayIconDropdownMenu(entries = entries, collapseOnSelection = true) {
        Icon(DamailIcons.More, contentDescription = stringResource(UiR.string.common_more))
    }
}

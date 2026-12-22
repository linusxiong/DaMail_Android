package app.damail.android.feature.reader.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.UnsubscribeInfo
import app.damail.android.core.ui.component.ActionSheet
import app.damail.android.core.ui.component.ActionTile
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.inInbox
import app.damail.android.feature.reader.inJunk
import app.damail.android.feature.reader.isOwn
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** Everything the panel can do. Tiles first, then the rows in the order of their groups. */
internal enum class PanelAction {
    Reply,
    ReplyAll,
    Forward,
    Delete,

    Remind,
    Flag,
    Unflag,
    MarkUnread,
    MarkRead,

    Move,
    Archive,
    Junk,
    NotJunk,
    JunkThread,
    NotJunkThread,

    Translate,
    ShowOriginal,
    ShowTranslation,
    TranslateAgain,
    Labels,
    Reanalyze,
    DismissNeedsReply,
    RestoreNeedsReply,

    AskAi,
    SearchSender,
    Unsubscribe,
    Source,
    ExpandAll,
    CollapseAll,
    Refresh,
}

/** What the panel must know beyond the message itself. */
internal data class PanelContext(
    /** The message is one of several: whole-conversation actions make sense. */
    val conversation: Boolean = false,
    /** Some message of the conversation is in Junk. */
    val threadInJunk: Boolean = false,
    /** The translation is on screen (as opposed to: exists, but the original was asked for). */
    val showingTranslation: Boolean = false,
    val translating: Boolean = false,
    val translateCooldown: Boolean = false,
    val reanalyzing: Boolean = false,
    /** A change is in flight. */
    val working: Boolean = false,
)

internal fun panelTiles(message: MessageDetail): List<PanelAction> = buildList {
    add(PanelAction.Reply)
    // With one recipient a reply already reaches everybody.
    if (message.to.size + message.cc.size > 1) add(PanelAction.ReplyAll)
    add(PanelAction.Forward)
    add(PanelAction.Delete)
}

/** The grouped rows for [message]: only what applies to it, in a fixed order. */
internal fun panelGroups(message: MessageDetail, context: PanelContext): List<List<PanelAction>> = listOf(
    buildList {
        // A reminder waits for an answer to mail the user sent; the server knows it by its Message-ID.
        if (message.isOwn && message.messageId != null) add(PanelAction.Remind)
        add(if (message.flagged) PanelAction.Unflag else PanelAction.Flag)
        add(if (message.seen) PanelAction.MarkUnread else PanelAction.MarkRead)
    },
    buildList {
        add(PanelAction.Move)
        if (message.inInbox) add(PanelAction.Archive)
        add(if (message.inJunk) PanelAction.NotJunk else PanelAction.Junk)
        if (context.conversation) add(if (context.threadInJunk) PanelAction.NotJunkThread else PanelAction.JunkThread)
    },
    buildList {
        when {
            message.translation == null -> add(PanelAction.Translate)

            else -> {
                add(if (context.showingTranslation) PanelAction.ShowOriginal else PanelAction.ShowTranslation)
                add(PanelAction.TranslateAgain)
            }
        }
        add(PanelAction.Labels)
        message.insight?.let { insight ->
            add(PanelAction.Reanalyze)
            if (insight.needsReply) add(PanelAction.DismissNeedsReply)
            if (!insight.needsReply && insight.replyDismissed) add(PanelAction.RestoreNeedsReply)
        }
    },
    buildList {
        add(PanelAction.AskAi)
        if (!message.from.address.isNullOrBlank()) add(PanelAction.SearchSender)
        if (!message.isOwn && message.unsubscribe != null) add(PanelAction.Unsubscribe)
        add(PanelAction.Source)
        if (context.conversation) {
            add(PanelAction.ExpandAll)
            add(PanelAction.CollapseAll)
        }
        add(PanelAction.Refresh)
    },
)

/** Whether a tap on [action] would do anything right now. */
internal fun panelEnabled(action: PanelAction, message: MessageDetail, context: PanelContext): Boolean = when (action) {
    // The answer has come: nothing left to be reminded of.
    PanelAction.Remind -> message.followUp?.status != FollowUpStatus.Replied

    PanelAction.Translate, PanelAction.TranslateAgain -> !context.translating && !context.translateCooldown

    PanelAction.Reanalyze -> !context.reanalyzing

    PanelAction.Unsubscribe -> message.unsubscribe?.unsubscribed.let { it == null || it.status == "failed" }

    PanelAction.Archive, PanelAction.Junk, PanelAction.NotJunk, PanelAction.JunkThread, PanelAction.NotJunkThread -> !context.working

    else -> true
}

/** The action panel of one message: who it is from, the four big tiles, and all the rest in groups. */
@Composable
internal fun MessagePanel(
    show: Boolean,
    message: MessageDetail,
    context: PanelContext,
    onDismiss: () -> Unit,
    onAction: (PanelAction) -> Unit,
) {
    val tiles =
        panelTiles(message).map { action ->
            ActionTile(icon(action), label(action), danger = action == PanelAction.Delete) { onAction(action) }
        }
    val line = remember(message) { message.insight?.summary?.takeIf { it.isNotBlank() } ?: snippetOf(message.text, message.html) }
    ActionSheet(
        show = show,
        onDismiss = onDismiss,
        avatar = { SenderAvatar(message.from.name, message.from.address, size = 44.dp) },
        title = senderName(message),
        subtitle = line,
        tiles = tiles,
    ) {
        panelGroups(message, context).forEach { group ->
            GroupCard(Modifier.padding(top = 16.dp)) {
                group.forEachIndexed { index, action ->
                    PanelRow(
                        text = label(action),
                        icon = icon(action),
                        iconTint = if (action == PanelAction.Unflag) AppleColors.Flag else Color.Unspecified,
                        value = value(action, message, context),
                        enabled = panelEnabled(action, message, context),
                        divider = index < group.lastIndex,
                        onClick = {
                            onDismiss()
                            onAction(action)
                        },
                    )
                }
            }
        }
    }
}

/** A row of a sheet: the words on the left, the icon on the right. */
@Composable
internal fun ColumnScope.PanelRow(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    iconTint: Color = Color.Unspecified,
    value: String? = null,
    enabled: Boolean = true,
    divider: Boolean = true,
) {
    GroupRow(
        title = text,
        value = value,
        enabled = enabled,
        divider = divider,
        onClick = onClick,
        trailing = {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.padding(start = 12.dp).size(24.dp),
                tint = iconTint.takeOrElse { MiuixTheme.colorScheme.onSurface },
            )
        },
    )
}

@Composable
private fun label(action: PanelAction): String = stringResource(
    when (action) {
        PanelAction.Reply -> R.string.reader_reply
        PanelAction.ReplyAll -> R.string.reader_reply_all
        PanelAction.Forward -> R.string.reader_forward
        PanelAction.Delete -> R.string.reader_delete
        PanelAction.Remind -> R.string.reader_follow_up
        PanelAction.Flag -> R.string.reader_flag
        PanelAction.Unflag -> R.string.reader_unflag
        PanelAction.MarkUnread -> R.string.reader_mark_unread
        PanelAction.MarkRead -> R.string.reader_mark_read
        PanelAction.Move -> R.string.reader_move_to
        PanelAction.Archive -> R.string.reader_archive
        PanelAction.Junk -> R.string.reader_junk
        PanelAction.NotJunk -> R.string.reader_not_junk
        PanelAction.JunkThread -> R.string.reader_junk_thread
        PanelAction.NotJunkThread -> R.string.reader_not_junk_thread
        PanelAction.Translate -> R.string.reader_translate
        PanelAction.ShowOriginal -> R.string.reader_show_original
        PanelAction.ShowTranslation -> R.string.reader_show_translation
        PanelAction.TranslateAgain -> R.string.reader_retranslate
        PanelAction.Labels -> R.string.reader_labels
        PanelAction.Reanalyze -> R.string.reader_reanalyze
        PanelAction.DismissNeedsReply -> R.string.reader_dismiss_needs_reply
        PanelAction.RestoreNeedsReply -> R.string.reader_restore_needs_reply
        PanelAction.AskAi -> R.string.reader_ask_ai
        PanelAction.SearchSender -> R.string.reader_search_sender
        PanelAction.Unsubscribe -> R.string.reader_unsubscribe
        PanelAction.Source -> R.string.reader_view_source
        PanelAction.ExpandAll -> R.string.reader_expand_all
        PanelAction.CollapseAll -> R.string.reader_collapse_all
        PanelAction.Refresh -> UiR.string.common_refresh
    },
)

@Composable
private fun icon(action: PanelAction): ImageVector = when (action) {
    PanelAction.Reply -> DamailIcons.Reply
    PanelAction.ReplyAll -> DamailIcons.ReplyAll
    PanelAction.Forward -> DamailIcons.Forward
    PanelAction.Delete -> DamailIcons.Delete
    PanelAction.Remind -> DamailIcons.Notifications
    PanelAction.Flag -> DamailIcons.Flag
    PanelAction.Unflag -> DamailIcons.FlagFilled
    PanelAction.MarkUnread -> DamailIcons.MarkUnread
    PanelAction.MarkRead -> DamailIcons.MarkRead
    PanelAction.Move -> DamailIcons.Folder
    PanelAction.Archive -> DamailIcons.Archive
    PanelAction.Junk, PanelAction.JunkThread -> DamailIcons.Junk
    PanelAction.NotJunk, PanelAction.NotJunkThread -> DamailIcons.MoveToInbox
    PanelAction.Translate, PanelAction.ShowTranslation, PanelAction.TranslateAgain, PanelAction.ShowOriginal -> DamailIcons.Translate
    PanelAction.Labels -> DamailIcons.Label
    PanelAction.Reanalyze -> DamailIcons.Sparkle
    PanelAction.DismissNeedsReply -> DamailIcons.Close
    PanelAction.RestoreNeedsReply -> DamailIcons.Undo
    PanelAction.AskAi -> DamailIcons.Chat
    PanelAction.SearchSender -> DamailIcons.Search
    PanelAction.Unsubscribe -> DamailIcons.Unsubscribe
    PanelAction.Source -> DamailIcons.Code
    PanelAction.ExpandAll -> DamailIcons.ExpandMore
    PanelAction.CollapseAll -> DamailIcons.ExpandLess
    PanelAction.Refresh -> DamailIcons.Refresh
}

/** Where a row has a state worth reading before the tap: the date of a reminder, an analysis under way. */
@Composable
private fun value(action: PanelAction, message: MessageDetail, context: PanelContext): String? = when (action) {
    PanelAction.Remind -> message.followUp?.let { reminderState(it) }
    PanelAction.Translate, PanelAction.TranslateAgain -> if (context.translating) stringResource(R.string.reader_translating) else null
    PanelAction.Reanalyze -> if (context.reanalyzing) stringResource(R.string.reader_reanalyzing) else null
    PanelAction.Unsubscribe -> message.unsubscribe?.let { unsubscribeState(it) }
    else -> null
}

@Composable
private fun reminderState(followUp: FollowUpBrief): String? = when (followUp.status) {
    FollowUpStatus.Due -> stringResource(R.string.reader_follow_up_due)
    FollowUpStatus.Replied -> stringResource(R.string.reader_follow_up_replied)
    FollowUpStatus.Done -> stringResource(R.string.reader_follow_up_done)
    else -> followUp.dueAt?.let { at -> remember(at) { Dates.short(at) } }
}

@Composable
private fun unsubscribeState(info: UnsubscribeInfo): String? = when (info.unsubscribed?.status) {
    null, "failed" -> null
    "unconfirmed" -> stringResource(R.string.reader_unsub_unconfirmed)
    "opened" -> stringResource(R.string.reader_unsub_opened)
    else -> stringResource(R.string.reader_unsub_done)
}

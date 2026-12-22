package app.damail.android.feature.mail.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.ActionSheet
import app.damail.android.core.ui.component.ActionTile
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.list.ListContext
import app.damail.android.feature.mail.list.RowAction
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * "More" on a row: answer, forward or delete the newest message, and the list's actions on the conversation. [thread]
 * null closes the sheet; it also hosts the folder list and the question before mail is deleted for good.
 */
@Composable
internal fun ThreadActionSheet(
    thread: ThreadSummary?,
    filter: MailFilter,
    context: ListContext,
    nav: MailNav,
    texts: RowTexts,
    callbacks: RowCallbacks,
    onDismiss: () -> Unit,
) {
    // The sheets keep showing their thread while they slide out.
    var last by remember { mutableStateOf<ThreadSummary?>(null) }
    if (thread != null && thread !== last) last = thread
    val current = last ?: return
    var moving by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val navigator = LocalNavigator.current
    val id = current.threadId

    fun compose(mode: ComposeMode) = navigator.push(Route.Compose(mode = mode, sourceMessageId = current.latestMessageId))

    ActionSheet(
        show = thread != null,
        onDismiss = onDismiss,
        avatar = { SenderAvatar(current.from.name, current.from.address, size = 44.dp) },
        title = texts.sender(current),
        subtitle = current.subject.ifBlank { texts.noSubject },
        tiles =
        listOf(
            ActionTile(DamailIcons.Reply, stringResource(R.string.mail_reply)) { compose(ComposeMode.Reply) },
            ActionTile(DamailIcons.ReplyAll, stringResource(R.string.mail_reply_all)) { compose(ComposeMode.ReplyAll) },
            ActionTile(DamailIcons.Forward, stringResource(R.string.mail_forward)) { compose(ComposeMode.Forward) },
            ActionTile(DamailIcons.Delete, stringResource(R.string.mail_action_trash), danger = true) {
                if (context.inTrash) confirming = true else callbacks.onSwipe(RowAction.Trash, id)
            },
        ),
    ) {
        fun act(action: RowAction) {
            onDismiss()
            callbacks.onSwipe(action, id)
        }
        Spacer(Modifier.height(GroupDefaults.Gap))
        GroupCard {
            val needsReply = current.hasNeedsReply || current.insight?.needsReply == true
            val dismissed = !needsReply && (current.hasReplyDismissed || current.insight?.replyDismissed == true)
            if (current.flagged) {
                Action(R.string.mail_action_unstar, DamailIcons.FlagFilled, tint = AppleColors.Flag) { act(RowAction.Unstar) }
            } else {
                Action(R.string.mail_action_star, DamailIcons.Flag) { act(RowAction.Star) }
            }
            if (current.unread) {
                Action(R.string.mail_action_read, DamailIcons.MarkRead, divider = needsReply || dismissed) { act(RowAction.Read) }
            } else {
                Action(R.string.mail_action_unread, DamailIcons.MarkUnread, divider = needsReply || dismissed) { act(RowAction.Unread) }
            }
            if (needsReply) {
                Action(R.string.mail_action_dismiss_reply, DamailIcons.DoneAll, divider = false) { act(RowAction.DismissNeedsReply) }
            } else if (dismissed) {
                Action(R.string.mail_action_restore_reply, DamailIcons.Undo, divider = false) { act(RowAction.RestoreNeedsReply) }
            }
        }
        val canJunk = !context.inJunk && !context.inTrash
        if (callbacks.onMove != null || context.canArchive || canJunk || context.inJunk) {
            Spacer(Modifier.height(GroupDefaults.Gap))
            GroupCard {
                val more = context.canArchive || canJunk || context.inJunk
                if (callbacks.onMove != null) {
                    Action(R.string.mail_action_move, DamailIcons.Folder, divider = more) {
                        onDismiss()
                        moving = true
                    }
                }
                if (context.canArchive) {
                    Action(R.string.mail_action_archive, DamailIcons.Archive, divider = canJunk) { act(RowAction.Archive) }
                }
                if (canJunk) Action(R.string.mail_action_junk, DamailIcons.Junk, divider = false) { act(RowAction.Junk) }
                if (context.inJunk) {
                    Action(R.string.mail_action_not_junk, DamailIcons.MoveToInbox, divider = false) { act(RowAction.Inbox) }
                }
            }
        }
    }
    MoveSheet(
        show = moving,
        threads = remember(current) { listOf(current) },
        filter = filter,
        nav = nav,
        texts = texts,
        onMove = { folder -> callbacks.onMove?.invoke(id, folder) },
        onAction = { callbacks.onSwipe(it, id) },
        onDismiss = { moving = false },
    )
    ConfirmDialog(
        show = confirming,
        title = pluralStringResource(R.plurals.mail_delete_forever_title, 1, 1),
        confirmText = stringResource(R.string.mail_action_delete_forever),
        destructive = true,
        onConfirm = { callbacks.onSwipe(RowAction.Delete, id) },
        onDismiss = { confirming = false },
    )
}

/** Text at the start, icon at the end: a command, not an entry that leads somewhere. */
@Composable
private fun Action(
    title: Int,
    icon: ImageVector,
    divider: Boolean = true,
    tint: Color = MiuixTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    GroupRow(
        title = stringResource(title),
        divider = divider,
        onClick = onClick,
        trailing = { Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = tint) },
    )
}

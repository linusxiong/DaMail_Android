package app.damail.android.feature.mail.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.list.ListContext
import app.damail.android.feature.mail.list.RowAction
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val StarColor = Color(0xFFFFB400)

/** What the selected threads allow, so each button shows the action that still does something. */
internal class SelectionFacts(selected: List<ThreadSummary>) {
    val anyUnread = selected.any { it.unread }
    val anyUnstarred = selected.any { !it.flagged }
    val anyNeedsReply = selected.any { it.hasNeedsReply || it.insight?.needsReply == true }
    val anyReplyDismissed = !anyNeedsReply && selected.any { it.hasReplyDismissed || it.insight?.replyDismissed == true }
}

/**
 * Bottom action bar while threads are selected: read/unread, star/unstar, archive (or back to the
 * inbox from junk), delete (permanent in Trash), and a menu with the rest. [onAction] receives the
 * action; permanent deletion is confirmed by the caller.
 */
@Composable
internal fun SelectionBar(
    facts: SelectionFacts,
    context: ListContext,
    bottomPadding: Dp,
    onAction: (RowAction) -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val items =
        buildList {
            add(DropdownItem(text = stringResource(R.string.mail_select_all), onClick = onSelectAll))
            if (facts.anyNeedsReply) {
                add(
                    DropdownItem(text = stringResource(R.string.mail_action_dismiss_reply), onClick = {
                        onAction(RowAction.DismissNeedsReply)
                    }),
                )
            } else if (facts.anyReplyDismissed) {
                add(
                    DropdownItem(text = stringResource(R.string.mail_action_restore_reply), onClick = {
                        onAction(RowAction.RestoreNeedsReply)
                    }),
                )
            }
            if (!context.inJunk && !context.inTrash) {
                add(DropdownItem(text = stringResource(R.string.mail_action_junk), onClick = { onAction(RowAction.Junk) }))
            }
        }
    Row(
        modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp + bottomPadding),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        if (facts.anyUnread) {
            BarButton(DamailIcons.MarkRead, stringResource(R.string.mail_action_read)) { onAction(RowAction.Read) }
        } else {
            BarButton(DamailIcons.MarkUnread, stringResource(R.string.mail_action_unread)) { onAction(RowAction.Unread) }
        }
        if (facts.anyUnstarred) {
            BarButton(DamailIcons.Star, stringResource(R.string.mail_action_star)) { onAction(RowAction.Star) }
        } else {
            BarButton(DamailIcons.StarFilled, stringResource(R.string.mail_action_unstar), tint = StarColor) { onAction(RowAction.Unstar) }
        }
        when {
            context.inJunk -> BarButton(DamailIcons.MoveToInbox, stringResource(R.string.mail_action_inbox)) { onAction(RowAction.Inbox) }

            context.canArchive -> BarButton(DamailIcons.Archive, stringResource(R.string.mail_action_archive)) {
                onAction(RowAction.Archive)
            }
        }
        if (context.inTrash) {
            BarButton(DamailIcons.Delete, stringResource(R.string.mail_action_delete_forever), tint = MiuixTheme.colorScheme.error) {
                onAction(RowAction.Delete)
            }
        } else {
            BarButton(DamailIcons.Delete, stringResource(R.string.mail_action_trash)) { onAction(RowAction.Trash) }
        }
        Box {
            BarButton(DamailIcons.More, stringResource(app.damail.android.core.ui.R.string.common_more)) { menu = true }
            ActionMenu(show = menu, items = items, onDismiss = { menu = false })
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, description: String, tint: Color = MiuixTheme.colorScheme.onSurface, onClick: () -> Unit) {
    IconButton(onClick = onClick, minWidth = 48.dp, minHeight = 48.dp) {
        Icon(icon, contentDescription = description, tint = tint)
    }
}

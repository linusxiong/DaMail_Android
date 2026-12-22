package app.damail.android.feature.mail.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.ActionMenuGroups
import app.damail.android.core.ui.component.PageToolbarDefaults
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassGroup
import app.damail.android.core.ui.component.glass.GlassGroupIcon
import app.damail.android.core.ui.component.menuIcon
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.list.ListContext
import app.damail.android.feature.mail.list.RowAction
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** miuix gives a popup menu at least this width. */
private val MenuMinWidth = 200.dp

/** What the selected threads allow, so the menu only offers what still does something. */
internal class SelectionFacts(selected: List<ThreadSummary>) {
    val any = selected.isNotEmpty()
    val anyUnread = selected.any { it.unread }
    val anyRead = selected.any { !it.unread }
    val anyStarred = selected.any { it.flagged }
    val anyUnstarred = selected.any { !it.flagged }
    val anyNeedsReply = selected.any { it.hasNeedsReply || it.insight?.needsReply == true }
    val anyReplyDismissed = !anyNeedsReply && selected.any { it.hasReplyDismissed || it.insight?.replyDismissed == true }
}

/**
 * Toolbar while threads are selected, one glass capsule: mark (a menu with flag, read state, needs-reply and junk),
 * archive (or back to the inbox from junk), move, delete (for good in Trash; the caller confirms that).
 *
 * Inside a page's `bottomToolbar` it only needs its width as [modifier]. A page without that toolbar passes the inset
 * below the bar as [bottomPadding] and gets the toolbar's margins. [onSelectAll]: offered in the menu where the page has
 * no button for it. [onMove]: opens the folder list.
 */
@Composable
internal fun SelectionBar(
    facts: SelectionFacts,
    context: ListContext,
    onAction: (RowAction) -> Unit,
    modifier: Modifier = Modifier,
    bottomPadding: Dp? = null,
    onSelectAll: (() -> Unit)? = null,
    onMove: (() -> Unit)? = null,
) {
    val outer =
        if (bottomPadding == null) {
            modifier
        } else {
            modifier.fillMaxWidth().padding(
                start = PageToolbarDefaults.SideMargin,
                end = PageToolbarDefaults.SideMargin,
                bottom = bottomPadding + PageToolbarDefaults.BottomGap,
            )
        }
    GlassGroup(outer, height = GlassDefaults.ToolbarButton) {
        var menu by remember { mutableStateOf(false) }
        Slot {
            GlassGroupIcon(DamailIcons.Flag, stringResource(R.string.mail_mark), onClick = { menu = true }, enabled = facts.any)
            // Menus end at the end of their anchor. This one is as wide as a menu and starts with the capsule, so that the
            // menu does too instead of being pushed against the edge of the screen.
            Box(Modifier.matchParentSize().wrapContentWidth(Alignment.Start, unbounded = true).width(MenuMinWidth)) {
                ActionMenuGroups(show = menu, groups = markMenu(facts, context, onAction, onSelectAll), onDismiss = { menu = false })
            }
        }
        when {
            context.inJunk -> Button(DamailIcons.MoveToInbox, R.string.mail_action_not_junk, facts.any) { onAction(RowAction.Inbox) }
            context.canArchive -> Button(DamailIcons.Archive, R.string.mail_action_archive, facts.any) { onAction(RowAction.Archive) }
        }
        if (onMove != null) Button(DamailIcons.Folder, R.string.mail_action_move, facts.any, onClick = onMove)
        if (context.inTrash) {
            Button(DamailIcons.Delete, R.string.mail_action_delete_forever, facts.any, MiuixTheme.colorScheme.error) {
                onAction(RowAction.Delete)
            }
        } else {
            Button(DamailIcons.Delete, R.string.mail_action_trash, facts.any) { onAction(RowAction.Trash) }
        }
    }
}

@Composable
private fun markMenu(
    facts: SelectionFacts,
    context: ListContext,
    onAction: (RowAction) -> Unit,
    onSelectAll: (() -> Unit)?,
): List<List<DropdownItem>> {
    @Composable
    fun item(text: Int, icon: ImageVector, action: RowAction) = DropdownItem(
        text = stringResource(text),
        icon = menuIcon(icon),
        onClick = { onAction(action) },
    )
    val all =
        if (onSelectAll != null) {
            listOf(
                DropdownItem(
                    text = stringResource(R.string.mail_select_all),
                    icon = menuIcon(DamailIcons.DoneAll),
                    onClick = onSelectAll,
                ),
            )
        } else {
            emptyList()
        }
    val marks =
        buildList {
            if (facts.anyUnstarred) add(item(R.string.mail_action_star, DamailIcons.Flag, RowAction.Star))
            if (facts.anyStarred) add(item(R.string.mail_action_unstar, DamailIcons.FlagFilled, RowAction.Unstar))
            if (facts.anyUnread) add(item(R.string.mail_action_read, DamailIcons.MarkRead, RowAction.Read))
            if (facts.anyRead) add(item(R.string.mail_action_unread, DamailIcons.MarkUnread, RowAction.Unread))
        }
    val rest =
        buildList {
            if (facts.anyNeedsReply) {
                add(item(R.string.mail_action_dismiss_reply, DamailIcons.DoneAll, RowAction.DismissNeedsReply))
            } else if (facts.anyReplyDismissed) {
                add(item(R.string.mail_action_restore_reply, DamailIcons.Undo, RowAction.RestoreNeedsReply))
            }
            if (!context.inJunk && !context.inTrash) add(item(R.string.mail_action_junk, DamailIcons.Junk, RowAction.Junk))
        }
    return listOf(all, marks, rest)
}

@Composable
private fun RowScope.Button(icon: ImageVector, description: Int, enabled: Boolean, tint: Color = Color.Unspecified, onClick: () -> Unit) =
    Slot { GlassGroupIcon(icon, stringResource(description), onClick = onClick, enabled = enabled, tint = tint) }

/** An equal share of the capsule's width. */
@Composable
private fun RowScope.Slot(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { content() }
}

package app.damail.android.feature.mail.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.Folder
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.SheetHeader
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.isInbox
import app.damail.android.feature.mail.list.RowAction
import app.damail.android.feature.mail.list.isInboxList

private const val DRAFTS = "\\Drafts"

/** Where threads can be moved to. */
internal sealed interface MoveTarget {
    /** One of the folders of the mailbox they are all in; not [enabled]: they are there already, or it takes no mail. */
    data class To(val folder: Folder, val enabled: Boolean) : MoveTarget

    /** Threads of several mailboxes: the places every mailbox has. */
    data class Everywhere(val action: RowAction) : MoveTarget
}

/** The targets for [threads] shown in the list [filter]. */
internal fun moveTargets(threads: List<ThreadSummary>, filter: MailFilter, nav: MailNav): List<MoveTarget> {
    val account = threads.flatMap { it.accountIds }.distinct().singleOrNull()
    // What a search inside the inbox finds is in the inbox as well.
    val inbox = isInboxList(filter.copy(query = null), nav)
    val context = nav.folderById[filter.folderId]
    if (account != null) {
        val folders = nav.syncedFolders(account)
        if (folders.isNotEmpty()) {
            return folders.map { folder ->
                val here = folder.id == context?.id || (inbox && folder.isInbox())
                MoveTarget.To(folder, enabled = !here && folder.specialUse != DRAFTS)
            }
        }
    }
    return buildList {
        if (!inbox) add(MoveTarget.Everywhere(RowAction.Inbox))
        if (inbox) add(MoveTarget.Everywhere(RowAction.Archive))
        add(MoveTarget.Everywhere(RowAction.Junk))
        add(MoveTarget.Everywhere(RowAction.Trash))
    }
}

/** The folders of a mailbox to move [threads] to, as a sheet like Mail's "move to a mailbox". */
@Composable
internal fun MoveSheet(
    show: Boolean,
    threads: List<ThreadSummary>,
    filter: MailFilter,
    nav: MailNav,
    texts: RowTexts,
    onMove: (folderId: Long) -> Unit,
    onAction: (RowAction) -> Unit,
    onDismiss: () -> Unit,
) {
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        val first = threads.firstOrNull()
        val targets = remember(threads, filter, nav) { moveTargets(threads, filter, nav) }
        Column(Modifier.fillMaxWidth()) {
            if (first != null) {
                SheetHeader(
                    avatar = { SenderAvatar(first.from.name, first.from.address, size = 44.dp) },
                    title = threads.map { texts.sender(it) }.distinct().joinToString(texts.participantSep),
                    subtitle =
                    if (threads.size == 1) {
                        first.subject.ifBlank { texts.noSubject }
                    } else {
                        pluralStringResource(R.plurals.mail_conversations, threads.size, threads.size)
                    },
                    onDismiss = onDismiss,
                )
            }
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(GroupDefaults.Gap))
                GroupCard {
                    targets.forEachIndexed { index, target ->
                        val divider = index < targets.lastIndex
                        when (target) {
                            is MoveTarget.To ->
                                GroupRow(
                                    title = folderName(target.folder),
                                    icon = target.folder.icon(),
                                    enabled = target.enabled,
                                    divider = divider,
                                    onClick = {
                                        onDismiss()
                                        onMove(target.folder.id)
                                    },
                                )

                            is MoveTarget.Everywhere ->
                                GroupRow(
                                    title = stringResource(target.action.placeRes()),
                                    icon = target.action.placeIcon(),
                                    divider = divider,
                                    onClick = {
                                        onDismiss()
                                        onAction(target.action)
                                    },
                                )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Folder.icon(): ImageVector = when {
    isInbox() -> DamailIcons.Inbox
    specialUse == "\\Sent" -> DamailIcons.Send
    specialUse == DRAFTS -> DamailIcons.Draft
    specialUse == MailNav.JUNK -> DamailIcons.Junk
    specialUse == MailNav.TRASH -> DamailIcons.Delete
    specialUse == "\\Archive" -> DamailIcons.Archive
    specialUse == "\\All" -> DamailIcons.AllInbox
    specialUse == "\\Flagged" -> DamailIcons.Flag
    else -> DamailIcons.Folder
}

private fun RowAction.placeRes(): Int = when (this) {
    RowAction.Inbox -> R.string.mail_folder_inbox
    RowAction.Archive -> R.string.mail_folder_archive
    RowAction.Junk -> R.string.mail_folder_junk
    else -> R.string.mail_folder_trash
}

@Composable
private fun RowAction.placeIcon(): ImageVector = when (this) {
    RowAction.Inbox -> DamailIcons.Inbox
    RowAction.Archive -> DamailIcons.Archive
    RowAction.Junk -> DamailIcons.Junk
    else -> DamailIcons.Delete
}

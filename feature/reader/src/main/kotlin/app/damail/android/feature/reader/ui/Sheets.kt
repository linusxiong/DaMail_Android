package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.Address
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.SheetHeader
import app.damail.android.core.ui.component.sheetMaxHeight
import app.damail.android.core.ui.component.softEdges
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** A sheet about one mail: who it is from and what it is about on top, [content] below, which scrolls by itself. */
@Composable
private fun MessageSheet(
    show: Boolean,
    message: MessageDetail,
    subject: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = sheetMaxHeight())) {
            SheetHeader(
                avatar = { SenderAvatar(message.from.name, message.from.address, size = 44.dp) },
                title = senderName(message),
                subtitle = subject,
                onDismiss = onDismiss,
            )
            content()
        }
    }
}

@Composable
private fun SheetLoading() {
    Box(Modifier.fillMaxWidth().height(160.dp)) { LoadingState() }
}

/**
 * "Move": the folders of the message's mailbox ([folders] is null while loading) in rows across the sheet, the folder
 * the mail is in ([current], a path) greyed.
 */
@Composable
internal fun FolderSheet(
    show: Boolean,
    message: MessageDetail,
    subject: String,
    folders: List<Folder>?,
    current: String?,
    onPick: (Folder) -> Unit,
    onDismiss: () -> Unit,
) {
    MessageSheet(show, message, subject, onDismiss) {
        if (folders == null) {
            SheetLoading()
        } else {
            // Lazy: a mailbox can have hundreds of folders, and they are here as the sheet starts to open.
            val list = rememberLazyListState()
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f, fill = false).softEdges(list),
                state = list,
                contentPadding = PaddingValues(top = 10.dp),
            ) {
                itemsIndexed(folders, key = { _, folder -> folder.id }, contentType = { _, _ -> "folder" }) { index, folder ->
                    GroupRow(
                        title = folderName(folder.path, folder.specialUse, folder.name),
                        icon = folderIcon(folder),
                        enabled = folder.path != current,
                        divider = index < folders.lastIndex,
                        onClick = {
                            onDismiss()
                            onPick(folder)
                        },
                    )
                }
            }
        }
    }
}

/** Checklist of labels; each tap adds or removes the label on the message right away. */
@Composable
internal fun LabelSheet(
    show: Boolean,
    message: MessageDetail,
    subject: String,
    labels: List<Label>?,
    onToggle: (Label, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val selected = message.labels.mapTo(HashSet()) { it.id }
    MessageSheet(show, message, subject, onDismiss) {
        if (labels == null) {
            SheetLoading()
        } else {
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).softEdges(scroll).verticalScroll(scroll)) {
                GroupCard(Modifier.padding(top = 16.dp)) {
                    labels.forEachIndexed { index, label ->
                        val on = label.id in selected
                        GroupRow(
                            title = localizedName(label.names, label.name),
                            leading = {
                                Box(
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(namedColor(label.color, MiuixTheme.colorScheme.onSurfaceVariantSummary)),
                                )
                            },
                            divider = index < labels.lastIndex,
                            onClick = { onToggle(label, !on) },
                            trailing = {
                                if (on) {
                                    Icon(
                                        DamailIcons.Check,
                                        contentDescription = stringResource(R.string.reader_label_on),
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** The contact card of the web's address popover: copy the address, find mail from/to them, write to them. */
@Composable
internal fun AddressSheet(
    show: Boolean,
    address: Address,
    onCopy: () -> Unit,
    onFrom: () -> Unit,
    onTo: () -> Unit,
    onWrite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val email = address.address.orEmpty()
    val act = { action: () -> Unit ->
        onDismiss()
        action()
    }
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            SheetHeader(
                avatar = { SenderAvatar(address.name, address.address, size = 44.dp) },
                title = address.name?.takeIf { it.isNotBlank() } ?: email.substringBefore('@'),
                subtitle = email,
                onDismiss = onDismiss,
            )
            GroupCard(Modifier.padding(top = 16.dp)) {
                PanelRow(stringResource(R.string.reader_write_to), DamailIcons.Pencil, onClick = { act(onWrite) })
                PanelRow(stringResource(R.string.reader_copy_address), DamailIcons.Copy, onClick = { act(onCopy) })
                PanelRow(stringResource(R.string.reader_from_them), DamailIcons.Inbox, onClick = { act(onFrom) })
                PanelRow(stringResource(R.string.reader_to_them), DamailIcons.Send, divider = false, onClick = { act(onTo) })
            }
        }
    }
}

/** Localized name of a folder: system folders by their special-use flag, everything else as the server names it. */
@Composable
internal fun folderName(path: String, specialUse: String?, name: String): String {
    if (path.equals("INBOX", ignoreCase = true)) return stringResource(R.string.reader_folder_inbox)
    return when (specialUse) {
        "\\Inbox" -> stringResource(R.string.reader_folder_inbox)
        "\\Sent" -> stringResource(R.string.reader_folder_sent)
        "\\Drafts" -> stringResource(R.string.reader_folder_drafts)
        "\\Trash" -> stringResource(R.string.reader_folder_trash)
        "\\Junk" -> stringResource(R.string.reader_folder_junk)
        "\\Archive" -> stringResource(R.string.reader_folder_archive)
        "\\All" -> stringResource(R.string.reader_folder_all)
        "\\Flagged" -> stringResource(R.string.reader_folder_flagged)
        else -> name
    }
}

@Composable
private fun folderIcon(folder: Folder): ImageVector = when {
    folder.path.equals("INBOX", ignoreCase = true) -> DamailIcons.Inbox

    else ->
        when (folder.specialUse) {
            "\\Inbox" -> DamailIcons.Inbox
            "\\Sent" -> DamailIcons.Send
            "\\Drafts" -> DamailIcons.Draft
            "\\Trash" -> DamailIcons.Delete
            "\\Junk" -> DamailIcons.Junk
            "\\Archive" -> DamailIcons.Archive
            "\\All" -> DamailIcons.AllInbox
            "\\Flagged" -> DamailIcons.Flag
            else -> DamailIcons.Folder
        }
}

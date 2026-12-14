package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
private fun SheetRow(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
    leading: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading()
        Text(text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (selected) {
            Icon(
                DamailIcons.Check,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** "Move to": the folders of the message's mailbox ([folders] is null while loading). */
@Composable
internal fun FolderSheet(folders: List<Folder>?, onPick: (Folder) -> Unit, onDismiss: () -> Unit) {
    OverlayBottomSheet(show = true, title = stringResource(R.string.reader_move_title), onDismissRequest = onDismiss) {
        if (folders == null) {
            Box(Modifier.fillMaxWidth().heightIn(min = 120.dp)) { LoadingState() }
        } else {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                folders.forEach { folder ->
                    SheetRow(folderName(folder), onClick = {
                        onPick(folder)
                    }, leading = { Icon(DamailIcons.Folder, contentDescription = null, modifier = Modifier.size(20.dp)) })
                }
            }
        }
    }
}

/** Checklist of labels; each tap adds or removes the label on the message right away. */
@Composable
internal fun LabelSheet(labels: List<Label>?, selected: Set<Long>, onToggle: (Label, Boolean) -> Unit, onDismiss: () -> Unit) {
    OverlayBottomSheet(show = true, title = stringResource(R.string.reader_label_choose), onDismissRequest = onDismiss) {
        if (labels == null) {
            Box(Modifier.fillMaxWidth().heightIn(min = 120.dp)) { LoadingState() }
        } else {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                labels.forEach { label ->
                    val on = label.id in selected
                    SheetRow(
                        text = localizedName(label.names, label.name),
                        selected = on,
                        onClick = { onToggle(label, !on) },
                        leading = {
                            Box(
                                Modifier.size(
                                    12.dp,
                                ).clip(CircleShape).background(namedColor(label.color, MiuixTheme.colorScheme.onSurfaceVariantSummary)),
                            )
                        },
                    )
                }
            }
        }
    }
}

/** The contact card of the web's address popover: copy the address, find mail from/to them, write to them. */
@Composable
internal fun AddressSheet(
    address: Address,
    onCopy: () -> Unit,
    onFrom: () -> Unit,
    onTo: () -> Unit,
    onWrite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val email = address.address.orEmpty()
    OverlayBottomSheet(show = true, onDismissRequest = onDismiss) {
        Column {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SenderAvatar(address.name, address.address, size = 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        address.name?.takeIf {
                            it.isNotBlank()
                        } ?: email.substringBefore('@'),
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        email,
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SheetRow(stringResource(R.string.reader_copy_address), onClick = onCopy, leading = {
                Icon(DamailIcons.Copy, contentDescription = null, modifier = Modifier.size(20.dp))
            })
            SheetRow(stringResource(R.string.reader_from_them), onClick = onFrom, leading = {
                Icon(DamailIcons.Inbox, contentDescription = null, modifier = Modifier.size(20.dp))
            })
            SheetRow(stringResource(R.string.reader_to_them), onClick = onTo, leading = {
                Icon(DamailIcons.Send, contentDescription = null, modifier = Modifier.size(20.dp))
            })
            SheetRow(stringResource(R.string.reader_write_to), onClick = onWrite, leading = {
                Icon(DamailIcons.Edit, contentDescription = null, modifier = Modifier.size(20.dp))
            })
        }
    }
}

/** Localized name of a folder: system folders by their special-use flag, everything else as the server names it. */
@Composable
internal fun folderName(folder: Folder): String {
    if (folder.path.equals("INBOX", ignoreCase = true)) return stringResource(R.string.reader_folder_inbox)
    return when (folder.specialUse) {
        "\\Inbox" -> stringResource(R.string.reader_folder_inbox)
        "\\Sent" -> stringResource(R.string.reader_folder_sent)
        "\\Drafts" -> stringResource(R.string.reader_folder_drafts)
        "\\Trash" -> stringResource(R.string.reader_folder_trash)
        "\\Junk" -> stringResource(R.string.reader_folder_junk)
        "\\Archive" -> stringResource(R.string.reader_folder_archive)
        "\\All" -> stringResource(R.string.reader_folder_all)
        "\\Flagged" -> stringResource(R.string.reader_folder_flagged)
        else -> folder.name
    }
}

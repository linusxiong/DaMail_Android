package app.damail.android.feature.mail.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownColors
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** A dropdown menu anchored to the box it is placed in; closes after an item is chosen. */
@Composable
internal fun ActionMenu(show: Boolean, items: List<DropdownItem>, onDismiss: () -> Unit) = ActionMenuGroups(show, listOf(items), onDismiss)

/** The same with a divider between the [groups]; empty ones are left out. */
@Composable
internal fun ActionMenuGroups(show: Boolean, groups: List<List<DropdownItem>>, onDismiss: () -> Unit) {
    val entries = remember(groups) { groups.filter { it.isNotEmpty() }.map { DropdownEntry(it) } }
    val colors: DropdownColors = DropdownDefaults.dropdownColors()
    OverlayDropdownPopup(
        entries = entries,
        show = show,
        onDismiss = onDismiss,
        onDismissFinished = {},
        maxHeight = null,
        dropdownColors = colors,
        renderInRootScaffold = true,
        // With several groups the default is to stay open (docs/mistakes.md).
        collapseOnSelection = true,
    )
}

/** The icon of a [DropdownItem]. */
internal fun menuIcon(icon: ImageVector): @Composable (Modifier) -> Unit = { modifier ->
    Icon(icon, contentDescription = null, modifier = modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface)
}

/** Cancel / confirm dialog for destructive or bulk actions. */
@Composable
internal fun ConfirmDialog(show: Boolean, title: String, confirmText: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    OverlayDialog(show = show, title = title, onDismissRequest = onDismiss) {
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(text = stringResource(UiR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            TextButton(
                text = confirmText,
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

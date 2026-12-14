package app.damail.android.feature.mail.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownColors
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import app.damail.android.core.ui.R as UiR

/** A dropdown menu anchored to the box it is placed in; closes after an item is chosen. */
@Composable
internal fun ActionMenu(show: Boolean, items: List<DropdownItem>, onDismiss: () -> Unit) {
    val entries = remember(items) { listOf(DropdownEntry(items)) }
    val colors: DropdownColors = DropdownDefaults.dropdownColors()
    OverlayDropdownPopup(
        entries = entries,
        show = show,
        onDismiss = onDismiss,
        onDismissFinished = {},
        maxHeight = null,
        dropdownColors = colors,
        renderInRootScaffold = true,
    )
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

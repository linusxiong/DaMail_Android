package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.DropdownColors
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** A dropdown menu anchored to the box it is placed in; closes after an item is chosen. */
@Composable
fun ActionMenu(show: Boolean, items: List<DropdownItem>, onDismiss: () -> Unit) = ActionMenuGroups(show, listOf(items), onDismiss)

/** The same with a divider between the [groups]; empty ones are left out. */
@Composable
fun ActionMenuGroups(show: Boolean, groups: List<List<DropdownItem>>, onDismiss: () -> Unit) {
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
fun menuIcon(icon: ImageVector): @Composable (Modifier) -> Unit = { modifier ->
    Icon(icon, contentDescription = null, modifier = modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface)
}

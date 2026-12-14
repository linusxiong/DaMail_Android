package app.damail.android.feature.reader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon

/** A dropdown row with an optional leading icon. */
internal fun menuItem(text: String, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit): DropdownItem {
    val iconContent: (@Composable (Modifier) -> Unit)? = if (icon ==
        null
    ) {
        null
    } else {
        { modifier -> Icon(icon, contentDescription = null, modifier = modifier) }
    }
    return DropdownItem(text = text, enabled = enabled, onClick = onClick, icon = iconContent)
}

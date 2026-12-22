package app.damail.android.feature.people.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.component.glass.glass
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.people.R
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The search capsule of a bottom toolbar as a real input: type, search, clear. */
@Composable
internal fun GlassSearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val focus = LocalFocusManager.current
    Row(
        modifier.glass().height(GlassDefaults.ToolbarButton).clip(CircleShape).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(DamailIcons.Search, contentDescription = null, modifier = Modifier.size(22.dp), tint = colors.onSurface)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f).semantics { contentDescription = placeholder },
            textStyle = TextStyle(fontSize = 16.sp, color = colors.onSurface),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().height(GlassDefaults.ToolbarButton), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            fontSize = 16.sp,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
        )
        if (value.isEmpty()) {
            Box(Modifier.size(6.dp))
        } else {
            Box(
                Modifier.size(GlassDefaults.ToolbarButton).clip(CircleShape).clickable(role = Role.Button) { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    DamailIcons.Close,
                    contentDescription = stringResource(R.string.people_search_clear),
                    modifier = Modifier.size(20.dp),
                    tint = colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}

/** Round toolbar button that opens a menu. [active] fills it blue: the menu holds a choice that narrows the list. */
@Composable
internal fun GlassMenuButton(icon: ImageVector, contentDescription: String, entries: List<DropdownEntry>, active: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    Box {
        GlassIconButton(icon, contentDescription, onClick = { show = true }, size = GlassDefaults.ToolbarButton, prominent = active)
        Menu(show, entries) { show = false }
    }
}

/** Like [GlassMenuButton], with the current choice written next to the icon. */
@Composable
internal fun GlassMenuCapsule(icon: ImageVector, text: String, contentDescription: String, items: List<DropdownItem>, active: Boolean) {
    val colors = MiuixTheme.colorScheme
    val content = if (active) colors.onPrimary else colors.onSurface
    var show by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .glass(tint = if (active) colors.primary else Color.Unspecified)
                .height(GlassDefaults.ToolbarButton)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = contentDescription,
                    role = Role.Button,
                ) { show = true }
                .padding(start = 14.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = content)
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = content, maxLines = 1)
        }
        StartMenu(show, items) { show = false }
    }
}

@Composable
private fun Menu(show: Boolean, entries: List<DropdownEntry>, onDismiss: () -> Unit) {
    OverlayDropdownPopup(
        entries = entries,
        show = show,
        onDismiss = onDismiss,
        onDismissFinished = {},
        maxHeight = null,
        dropdownColors = DropdownDefaults.dropdownColors(),
        renderInRootScaffold = true,
        // Two groups in one menu would otherwise stay open after a pick (docs/mistakes.md).
        collapseOnSelection = true,
    )
}

/**
 * A one-group menu that starts at the left edge of its button. miuix's [OverlayDropdownPopup] always ends at the right edge,
 * which pushes the menu of a button at the left of the page against the edge of the screen.
 */
@Composable
private fun StartMenu(show: Boolean, items: List<DropdownItem>, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    OverlayListPopup(show = show, alignment = PopupPositionProvider.Align.Start, onDismissRequest = onDismiss) {
        ListPopupColumn {
            items.forEachIndexed { index, item ->
                DropdownImpl(item, items.size, item.selected, index, onSelectedIndexChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    item.onClick?.invoke()
                    onDismiss()
                })
            }
        }
    }
}

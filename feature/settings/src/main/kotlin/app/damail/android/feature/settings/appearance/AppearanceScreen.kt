package app.damail.android.feature.settings.appearance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupSwitchRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.KeyColor
import app.damail.android.core.ui.theme.KeyColors
import app.damail.android.feature.settings.FirstCardGap
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.endSpace
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

private const val SWATCHES_PER_ROW = 6

/**
 * Color mode, Monet (with its seed color and pure black page), blur, and the category tabs of the inbox. Applied live
 * because `MainActivity` observes the same settings. The seed and pure black only matter with Monet on, so
 * they are shown only then (as in KernelSU).
 */
@Composable
fun AppearanceScreen() {
    val vm = graphViewModel { AppearanceViewModel(it.settingsStore) }
    val settings by vm.settings.collectAsStateWithLifecycle()

    PageScaffold(title = stringResource(R.string.settings_appearance), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "mode", contentType = "mode") {
                SettingsCard(top = FirstCardGap) { ThemeModePicker(settings.themeMode, vm::setThemeMode) }
            }
            item(key = "colors", contentType = "card") {
                SettingsCard {
                    GroupSwitchRow(
                        title = stringResource(R.string.settings_dynamic_color),
                        checked = settings.dynamicColor,
                        onCheckedChange = vm::setDynamicColor,
                    )
                    AnimatedVisibility(visible = settings.dynamicColor) {
                        Column {
                            KeyColorRow(selected = settings.keyColor, onSelect = vm::setKeyColor)
                            GroupSwitchRow(
                                title = stringResource(R.string.settings_pure_black),
                                checked = settings.pureBlack,
                                onCheckedChange = vm::setPureBlack,
                            )
                        }
                    }
                    GroupSwitchRow(
                        title = stringResource(R.string.settings_blur),
                        checked = settings.blur,
                        onCheckedChange = vm::setBlur,
                        divider = false,
                    )
                }
            }
            item(key = "inbox", contentType = "card") {
                SettingsCard {
                    GroupSwitchRow(
                        title = stringResource(R.string.settings_mail_categories),
                        checked = settings.mailCategories,
                        onCheckedChange = vm::setMailCategories,
                        divider = false,
                    )
                }
            }
            endSpace()
        }
    }
}

@Composable
private fun KeyColorRow(selected: Int, onSelect: (Int) -> Unit) {
    Column(
        Modifier.fillMaxWidth().rowDivider().padding(horizontal = GroupDefaults.Inset, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.settings_key_color), fontSize = 17.sp, lineHeight = 22.sp)
        KeyColorSwatches(selected, onSelect)
    }
}

/** The preset seeds as circles, a check on the selected one; the first is the wallpaper default. */
@Composable
private fun KeyColorSwatches(selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KeyColors.chunked(SWATCHES_PER_ROW).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { color -> KeyColorSwatch(color, selected = color.argb == selected, onClick = { onSelect(color.argb) }) }
                // Keep the circles of a short last row on the same grid as the full rows.
                repeat(SWATCHES_PER_ROW - row.size) { Spacer(Modifier.size(SwatchTouchSize)) }
            }
        }
    }
}

private val SwatchTouchSize = 48.dp
private val SwatchSize = 36.dp

@Composable
private fun KeyColorSwatch(color: KeyColor, selected: Boolean, onClick: () -> Unit) {
    val fill = if (color.argb == 0) colorResource(android.R.color.system_accent1_500) else Color(color.argb)
    val checkTint = if (fill.luminance() > 0.5f) Color.Black else Color.White
    val name = stringResource(color.name)
    // The touch target is 48 dp; the visible circle is smaller.
    Box(
        Modifier
            .size(SwatchTouchSize)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(SwatchSize).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
            if (selected) Icon(DamailIcons.Check, contentDescription = null, tint = checkTint)
        }
    }
}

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.KeyColor
import app.damail.android.core.ui.theme.KeyColors
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

private const val SWATCHES_PER_ROW = 6

/**
 * Color mode, Monet (with its seed color and pure black page), and blur. Applied live because
 * `MainActivity` observes the same settings. The seed and pure black only matter with Monet on, so
 * they are shown only then (as in KernelSU).
 */
@Composable
fun AppearanceScreen() {
    val vm = graphViewModel { AppearanceViewModel(it.settingsStore) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val system = stringResource(R.string.settings_follow_system)
    val light = stringResource(R.string.settings_theme_light)
    val dark = stringResource(R.string.settings_theme_dark)
    val modes = remember(system, light, dark) { listOf(system, light, dark) }

    PageScaffold(title = stringResource(R.string.settings_appearance), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "theme", contentType = "card") {
                SettingsCard {
                    OverlayDropdownPreference(
                        title = stringResource(R.string.settings_theme_mode),
                        items = modes,
                        selectedIndex = settings.themeMode.ordinal,
                        onSelectedIndexChange = { vm.setThemeMode(ThemeMode.entries[it]) },
                        startAction = { RowIcon(DamailIcons.Palette) },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.settings_dynamic_color),
                        checked = settings.dynamicColor,
                        onCheckedChange = vm::setDynamicColor,
                    )
                    AnimatedVisibility(visible = settings.dynamicColor) {
                        Column {
                            BasicComponent(
                                title = stringResource(R.string.settings_key_color),
                                bottomAction = { KeyColorSwatches(selected = settings.keyColor, onSelect = vm::setKeyColor) },
                            )
                            SwitchPreference(
                                title = stringResource(R.string.settings_pure_black),
                                checked = settings.pureBlack,
                                onCheckedChange = vm::setPureBlack,
                            )
                        }
                    }
                }
            }
            item(key = "effects", contentType = "card") {
                SettingsCard {
                    SwitchPreference(
                        title = stringResource(R.string.settings_blur),
                        checked = settings.blur,
                        onCheckedChange = vm::setBlur,
                    )
                }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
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

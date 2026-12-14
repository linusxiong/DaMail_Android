package app.damail.android.feature.settings.appearance

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

/** Theme mode and dynamic color, applied live because `MainActivity` observes the same settings. */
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
                }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

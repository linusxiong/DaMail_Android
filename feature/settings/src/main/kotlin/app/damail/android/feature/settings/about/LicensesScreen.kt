package app.damail.android.feature.settings.about

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.util.openUrl
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import top.yukonga.miuix.kmp.preference.ArrowPreference

/** Static list of the open-source libraries the app is built on (see [OpenSourceLibraries]). */
@Composable
fun LicensesScreen() {
    val context = LocalContext.current
    PageScaffold(title = stringResource(R.string.settings_licenses), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            items(OpenSourceLibraries, key = { it.name }, contentType = { "library" }) { library ->
                SettingsCard {
                    ArrowPreference(title = library.name, summary = library.license, onClick = { context.openUrl(library.url) })
                }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

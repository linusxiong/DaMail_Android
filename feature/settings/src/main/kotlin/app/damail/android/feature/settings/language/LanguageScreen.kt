package app.damail.android.feature.settings.language

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.GroupCheckRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.feature.settings.FirstCardGap
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.endSpace

/** The app language (Android 13+): follow the system, or one of the two the app has. */
@Composable
fun LanguageScreen() {
    val graph = LocalAppGraph.current
    val setting = remember(graph) { graph.languageSetting() }
    val current by setting.current.collectAsStateWithLifecycle()
    LaunchedEffect(setting) { setting.refresh() }
    LanguageSaveFailure(setting)
    PageScaffold(title = stringResource(R.string.settings_language), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "languages", contentType = "card") {
                SettingsCard(Modifier.selectableGroup(), top = FirstCardGap) {
                    AppLanguage.entries.forEach { language ->
                        GroupCheckRow(
                            title = language.label(),
                            selected = language == current,
                            onClick = { setting.choose(language) },
                            divider = language != AppLanguage.entries.last(),
                        )
                    }
                }
            }
            endSpace()
        }
    }
}

@Composable
internal fun AppLanguage.label(): String = stringResource(
    when (this) {
        AppLanguage.System -> R.string.settings_follow_system
        AppLanguage.ZhCn -> R.string.settings_language_zh
        AppLanguage.En -> R.string.settings_language_en
    },
)

/** Says once that the language did not reach the account, on whichever of the two pages is on screen. */
@Composable
internal fun LanguageSaveFailure(setting: LanguageSetting) {
    val context = LocalContext.current
    val failed by setting.saveFailed.collectAsStateWithLifecycle()
    LaunchedEffect(failed) {
        if (failed && setting.takeSaveFailed()) Toast.makeText(context, R.string.settings_locale_save_failed, Toast.LENGTH_SHORT).show()
    }
}

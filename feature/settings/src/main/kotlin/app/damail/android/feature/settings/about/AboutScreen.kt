package app.damail.android.feature.settings.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.settings.ExternalIcon
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowSpinner
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.endSpace
import app.damail.android.feature.settings.settingsRepository
import app.damail.android.feature.settings.update.appUpdater
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/** This Android client's repository: source, releases and the issue tracker for app feedback. */
internal const val PROJECT_URL = "https://github.com/linusxiong/DaMail_Android"

/** App version, this app's own update, the server's update status, project links, and licenses. */
@Composable
fun AboutScreen() {
    val vm = graphViewModel { AboutViewModel(it.settingsRepository(), it.versionName) }
    val graph = LocalAppGraph.current
    val updater = remember(graph) { graph.appUpdater() }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val navigator = LocalNavigator.current

    PageScaffold(title = stringResource(R.string.settings_about), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "header", contentType = "header") { AppHeader(state.versionName) }
            if (updater.enabled) {
                item(key = "app_update", contentType = "card") { AppUpdateCard(updater) }
            }
            item(key = "server", contentType = "card") { ServerUpdateCard(state, onCheck = vm::check) }
            item(key = "links", contentType = "card") {
                SettingsCard {
                    GroupRow(
                        title = stringResource(R.string.settings_github),
                        onClick = { context.openUrl(PROJECT_URL) },
                        trailing = { ExternalIcon() },
                    )
                    GroupRow(
                        title = stringResource(R.string.settings_feedback),
                        divider = false,
                        onClick = { context.openUrl("$PROJECT_URL/issues") },
                        trailing = { ExternalIcon() },
                    )
                }
            }
            item(key = "licenses", contentType = "card") {
                SettingsCard {
                    GroupRow(
                        title = stringResource(R.string.settings_diagnostics),
                        chevron = true,
                        onClick = { navigator.push(Route.Diagnostics) },
                    )
                    GroupRow(
                        title = stringResource(R.string.settings_licenses),
                        chevron = true,
                        divider = false,
                        onClick = { navigator.push(Route.Licenses) },
                    )
                }
            }
            endSpace()
        }
    }
}

@Composable
private fun AppHeader(versionName: String) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(ImageVector.vectorResource(CoreR.drawable.damail_logo), contentDescription = null, modifier = Modifier.size(84.dp))
        Text(
            "DaMail",
            modifier = Modifier.padding(top = 12.dp),
            fontSize = 24.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.settings_version, versionName),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/** What the server knows about its own newest release, when it looked, and "look again". */
@Composable
private fun ServerUpdateCard(state: AboutUiState, onCheck: () -> Unit) {
    val context = LocalContext.current
    val updates = state.updates
    val latest = updates?.latest
    val canCheck = updates?.enabled != false
    SettingsCard {
        when {
            updates == null -> state.error?.let { GroupRow(title = it.userMessage(), onClick = onCheck) }

            !updates.enabled -> GroupRow(title = stringResource(R.string.settings_check_disabled), divider = false)

            latest != null -> {
                // The URL comes from the server; only web links are opened (docs/spec/security.md).
                val web = latest.url.isWebLink()
                GroupRow(
                    title = stringResource(R.string.settings_latest_server),
                    value = latest.tag,
                    onClick = if (web) ({ context.openUrl(latest.url) }) else null,
                    trailing = { if (web) ExternalIcon(stringResource(R.string.settings_view_changes)) },
                )
            }

            updates.error != null -> GroupRow(title = stringResource(R.string.settings_check_failed, updates.error.orEmpty()))

            else -> GroupRow(title = stringResource(R.string.settings_no_remote_release))
        }
        if (updates != null && updates.enabled) {
            updates.checkedAt?.let(Dates::full)?.takeIf { it.isNotEmpty() }?.let { checkedAt ->
                GroupRow(title = stringResource(R.string.settings_last_checked), value = checkedAt)
            }
        }
        if (canCheck) {
            GroupRow(
                title = stringResource(R.string.settings_check_updates),
                titleColor = MiuixTheme.colorScheme.primary,
                divider = false,
                onClick = onCheck.takeUnless { state.loading },
                trailing = { if (state.loading) RowSpinner() },
            )
        }
    }
}

private fun String.isWebLink(): Boolean = startsWith("https://") || startsWith("http://")

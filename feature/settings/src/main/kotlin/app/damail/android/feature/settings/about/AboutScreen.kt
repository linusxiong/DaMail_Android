package app.damail.android.feature.settings.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.settingsRepository
import app.damail.android.feature.settings.update.appUpdater
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
            item(key = "header", contentType = "header") {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("DaMail", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.settings_version, state.versionName),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            if (updater.enabled) {
                item(key = "app_update", contentType = "card") { AppUpdateCard(updater) }
            }
            item(key = "server", contentType = "card") {
                SettingsCard {
                    val updates = state.updates
                    val latest = updates?.latest
                    val checkedAt = updates?.checkedAt?.let(Dates::full)?.takeIf { it.isNotEmpty() }
                    when {
                        updates == null && state.error != null ->
                            BasicComponent(title = state.error?.userMessage().orEmpty(), onClick = vm::check)

                        updates == null -> BasicComponent(title = stringResource(R.string.settings_check_updates))

                        !updates.enabled -> BasicComponent(title = stringResource(R.string.settings_check_disabled))

                        latest != null ->
                            BasicComponent(
                                title = stringResource(R.string.settings_latest_is, latest.tag),
                                summary = checkedAt?.let { stringResource(R.string.settings_last_checked, it) },
                                endActions = {
                                    Icon(
                                        DamailIcons.OpenInNew,
                                        contentDescription = stringResource(R.string.settings_view_changes),
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                },
                                // The URL comes from the server; only web links are opened (docs/spec/security.md).
                                enabled = latest.url.isWebLink(),
                                onClick = { context.openUrl(latest.url) },
                            )

                        updates.error != null ->
                            BasicComponent(
                                title = stringResource(R.string.settings_check_failed, updates.error.orEmpty()),
                                summary = checkedAt?.let { stringResource(R.string.settings_last_checked, it) },
                            )

                        else ->
                            BasicComponent(
                                title = stringResource(R.string.settings_no_remote_release),
                                summary = checkedAt?.let { stringResource(R.string.settings_last_checked, it) },
                            )
                    }
                    if (state.updates?.enabled != false) {
                        BasicComponent(
                            title = stringResource(R.string.settings_check_updates),
                            endActions = {
                                if (state.loading) InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp)
                            },
                            enabled = !state.loading,
                            onClick = vm::check,
                        )
                    }
                }
            }
            item(key = "links", contentType = "card") {
                SettingsCard {
                    ArrowPreference(
                        title = stringResource(R.string.settings_github),
                        startAction = { RowIcon(DamailIcons.Link) },
                        onClick = { context.openUrl(PROJECT_URL) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_feedback),
                        startAction = { RowIcon(DamailIcons.Flag) },
                        onClick = { context.openUrl("$PROJECT_URL/issues") },
                    )
                }
            }
            item(key = "licenses", contentType = "card") {
                SettingsCard {
                    ArrowPreference(
                        title = stringResource(R.string.settings_diagnostics),
                        startAction = { RowIcon(DamailIcons.BugReport) },
                        onClick = { navigator.push(Route.Diagnostics) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_licenses),
                        startAction = { RowIcon(DamailIcons.Report) },
                        onClick = { navigator.push(Route.Licenses) },
                    )
                }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

private fun String.isWebLink(): Boolean = startsWith("https://") || startsWith("http://")

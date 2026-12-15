package app.damail.android.feature.settings.diagnostics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.crash.CrashKind
import app.damail.android.core.crash.CrashReport
import app.damail.android.core.crash.ReportStatus
import app.damail.android.core.crash.SendPolicy
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.ToastEffect
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import app.damail.android.core.ui.R as UiR

/** Stored crash, native-crash and ANR reports, newest first, and the standing choice about sending them. */
@Composable
fun DiagnosticsScreen() {
    val vm = graphViewModel { DiagnosticsViewModel(it.crashReporter(), it.appScope) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val debugTools = LocalDiagnosticsDebugTools.current
    var confirmClear by remember { mutableStateOf(false) }
    val sentText = stringResource(R.string.settings_diag_send_ok)
    val failedText = stringResource(R.string.settings_diag_send_failed)
    ToastEffect(message = state.notice?.let { if (it == Notice.Sent) sentText else failedText }, onShown = vm::noticeShown)

    val policies = listOf(
        stringResource(R.string.settings_diag_policy_ask),
        stringResource(R.string.settings_diag_policy_always),
        stringResource(R.string.settings_diag_policy_never),
    )
    PageScaffold(title = stringResource(R.string.settings_diagnostics), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "policy", contentType = "card") {
                SettingsCard {
                    OverlayDropdownPreference(
                        title = stringResource(R.string.settings_diag_policy),
                        items = policies,
                        selectedIndex = state.policy.ordinal,
                        onSelectedIndexChange = { vm.setPolicy(SendPolicy.entries[it]) },
                        startAction = { RowIcon(DamailIcons.BugReport) },
                    )
                }
            }
            if (state.reports.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.settings_diag_empty), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            } else {
                item(key = "reports", contentType = "card") {
                    SettingsCard {
                        // At most ten reports are kept (CrashStore), so a plain column of rows is enough.
                        state.reports.forEach { report ->
                            ReportRow(report, onClick = { navigator.push(Route.DiagnosticReport(report.id)) })
                        }
                    }
                }
                item(key = "clear", contentType = "card") {
                    SettingsCard {
                        BasicComponent(
                            title = stringResource(R.string.settings_diag_clear),
                            titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
                            startAction = { RowIcon(DamailIcons.Delete, tint = MiuixTheme.colorScheme.error) },
                            onClick = { confirmClear = true },
                        )
                    }
                }
            }
            if (debugTools != null) {
                item(key = "debug", contentType = "card") { debugTools() }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }

    OverlayDialog(show = confirmClear, title = stringResource(R.string.settings_diag_clear_title), onDismissRequest = {
        confirmClear = false
    }) {
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            TextButton(text = stringResource(UiR.string.common_cancel), onClick = { confirmClear = false }, modifier = Modifier.weight(1f))
            Spacer(Modifier.padding(start = 20.dp))
            TextButton(
                text = stringResource(R.string.settings_diag_clear),
                onClick = {
                    confirmClear = false
                    vm.clear()
                },
                modifier = Modifier.weight(1f),
                colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary(
                    color = MiuixTheme.colorScheme.error,
                    textColor = MiuixTheme.colorScheme.onError,
                ),
            )
        }
    }
}

@Composable
private fun ReportRow(report: CrashReport, onClick: () -> Unit) {
    val kind = stringResource(
        when (report.kind) {
            CrashKind.Jvm -> R.string.settings_diag_kind_crash
            CrashKind.Native -> R.string.settings_diag_kind_native
            CrashKind.Anr -> R.string.settings_diag_kind_anr
        },
    )
    val time = remember(report.timeMillis) { Dates.full(Instant.ofEpochMilli(report.timeMillis).toString()) }
    val sent = if (report.status == ReportStatus.Sent) " · " + stringResource(R.string.settings_diag_sent) else ""
    BasicComponent(title = report.title, summary = "$time · $kind$sent", onClick = onClick)
}

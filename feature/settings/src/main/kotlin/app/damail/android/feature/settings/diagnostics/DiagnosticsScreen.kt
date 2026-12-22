package app.damail.android.feature.settings.diagnostics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.crash.CrashKind
import app.damail.android.core.crash.CrashReport
import app.damail.android.core.crash.ReportStatus
import app.damail.android.core.crash.SendPolicy
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.GroupButtonRow
import app.damail.android.core.ui.component.GroupCheckRow
import app.damail.android.core.ui.component.GroupHeader
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.ToastEffect
import app.damail.android.feature.settings.endSpace
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant

/** Stored crash, native-crash and ANR reports, newest first, and the standing choice about sending them. */
@Composable
fun DiagnosticsScreen() {
    val vm = graphViewModel { DiagnosticsViewModel(it.crashReporter(), it.appScope) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val debugTools = LocalDiagnosticsDebugTools.current
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val sentText = stringResource(R.string.settings_diag_send_ok)
    val failedText = stringResource(R.string.settings_diag_send_failed)
    ToastEffect(message = state.notice?.let { if (it == Notice.Sent) sentText else failedText }, onShown = vm::noticeShown)

    PageScaffold(title = stringResource(R.string.settings_diagnostics), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "policy", contentType = "policy") {
                GroupHeader(stringResource(R.string.settings_diag_policy))
                SettingsCard(Modifier.selectableGroup(), top = 0.dp) {
                    SendPolicy.entries.forEach { policy ->
                        GroupCheckRow(
                            title = policy.label(),
                            selected = policy == state.policy,
                            onClick = { vm.setPolicy(policy) },
                            divider = policy != SendPolicy.entries.last(),
                        )
                    }
                }
            }
            if (state.reports.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.settings_diag_empty),
                            fontSize = 17.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                item(key = "reports", contentType = "card") {
                    SettingsCard {
                        // At most ten reports are kept (CrashStore), so a plain column of rows is enough.
                        state.reports.forEach { report ->
                            ReportRow(
                                report,
                                onClick = { navigator.push(Route.DiagnosticReport(report.id)) },
                                divider = report !== state.reports.last(),
                            )
                        }
                    }
                }
                item(key = "clear", contentType = "card") {
                    SettingsCard {
                        GroupButtonRow(
                            text = stringResource(R.string.settings_diag_clear),
                            color = MiuixTheme.colorScheme.error,
                            onClick = { confirmClear = true },
                        )
                    }
                }
            }
            if (debugTools != null) {
                item(key = "debug", contentType = "debug") { debugTools() }
            }
            endSpace()
        }
    }

    AppAlert(
        show = confirmClear,
        title = stringResource(R.string.settings_diag_clear_title),
        confirmText = stringResource(R.string.settings_diag_clear),
        destructive = true,
        onConfirm = {
            confirmClear = false
            vm.clear()
        },
        onDismissRequest = { confirmClear = false },
    )
}

@Composable
private fun SendPolicy.label(): String = stringResource(
    when (this) {
        SendPolicy.Ask -> R.string.settings_diag_policy_ask
        SendPolicy.Always -> R.string.settings_diag_policy_always
        SendPolicy.Never -> R.string.settings_diag_policy_never
    },
)

@Composable
private fun ReportRow(report: CrashReport, onClick: () -> Unit, divider: Boolean) {
    val kind = stringResource(
        when (report.kind) {
            CrashKind.Jvm -> R.string.settings_diag_kind_crash
            CrashKind.Native -> R.string.settings_diag_kind_native
            CrashKind.Anr -> R.string.settings_diag_kind_anr
        },
    )
    val time = remember(report.timeMillis) { Dates.full(Instant.ofEpochMilli(report.timeMillis).toString()) }
    val sent = if (report.status == ReportStatus.Sent) " · " + stringResource(R.string.settings_diag_sent) else ""
    GroupRow(title = report.title, summary = "$time · $kind$sent", chevron = true, divider = divider, onClick = onClick)
}

package app.damail.android.feature.settings.diagnostics

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.crash.ReportStatus
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.openUrl
import app.damail.android.feature.settings.FirstCardGap
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowSpinner
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.ToastEffect
import app.damail.android.feature.settings.endSpace
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/**
 * One report: Send (GlitchTip), Share, Copy, Report on GitHub, Delete, and the full text, which is the
 * redacted text those actions carry.
 */
@Composable
fun DiagnosticReportScreen(id: String) {
    val vm = graphViewModel(key = "diagnostic-report-$id") { ReportViewModel(it.crashReporter(), id, it.appScope) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pop = rememberPop()
    val report = state.report
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val sentText = stringResource(R.string.settings_diag_send_ok)
    val failedText = stringResource(R.string.settings_diag_send_failed)
    ToastEffect(message = state.notice?.let { if (it == Notice.Sent) sentText else failedText }, onShown = vm::noticeShown)

    PageScaffold(title = report?.title.orEmpty(), onBack = pop, largeTitle = false) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (report != null) {
                item(key = "actions", contentType = "card") {
                    SettingsCard(top = FirstCardGap) {
                        GroupRow(
                            title = stringResource(R.string.settings_diag_send),
                            icon = DamailIcons.Send,
                            value = if (report.status == ReportStatus.Sent) stringResource(R.string.settings_diag_sent) else null,
                            onClick = vm::send.takeUnless { state.sending },
                            trailing = { if (state.sending) RowSpinner() },
                        )
                        GroupRow(
                            title = stringResource(R.string.settings_diag_share),
                            icon = DamailIcons.Share,
                            onClick = {
                                scope.launch { ReportActions.share(context, state.text, ReportActions.fileName(report.timeMillis)) }
                            },
                        )
                        GroupRow(
                            title = stringResource(UiR.string.common_copy),
                            icon = DamailIcons.Copy,
                            onClick = { ReportActions.copy(context, state.text) },
                        )
                        GroupRow(
                            title = stringResource(R.string.settings_diag_github),
                            icon = DamailIcons.OpenInNew,
                            onClick = { context.openUrl(vm.issueUrl(report)) },
                        )
                        GroupRow(
                            title = stringResource(UiR.string.common_delete),
                            icon = DamailIcons.Delete,
                            iconTint = MiuixTheme.colorScheme.error,
                            titleColor = MiuixTheme.colorScheme.error,
                            divider = false,
                            onClick = { confirmDelete = true },
                        )
                    }
                }
                item(key = "text", contentType = "text") {
                    SettingsCard {
                        Text(
                            text = state.text,
                            modifier = Modifier.fillMaxWidth().padding(GroupDefaults.Inset),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
                // Inside the `if`: an end item that exists before the report loads would anchor the scroll position to the bottom.
                endSpace()
            }
        }
    }

    AppAlert(
        show = confirmDelete,
        title = stringResource(R.string.settings_diag_delete_title),
        confirmText = stringResource(UiR.string.common_delete),
        destructive = true,
        onConfirm = {
            confirmDelete = false
            vm.delete()
            pop()
        },
        onDismissRequest = { confirmDelete = false },
    )
}

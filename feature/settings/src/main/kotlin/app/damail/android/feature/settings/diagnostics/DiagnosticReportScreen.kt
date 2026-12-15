package app.damail.android.feature.settings.diagnostics

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.crash.ReportStatus
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.openUrl
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.ToastEffect
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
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

    val sentText = stringResource(R.string.settings_diag_send_ok)
    val failedText = stringResource(R.string.settings_diag_send_failed)
    ToastEffect(message = state.notice?.let { if (it == Notice.Sent) sentText else failedText }, onShown = vm::noticeShown)

    PageScaffold(title = report?.title.orEmpty(), onBack = pop, largeTitle = false) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (report != null) {
                item(key = "actions", contentType = "card") {
                    SettingsCard {
                        BasicComponent(
                            title = stringResource(R.string.settings_diag_send),
                            summary = if (report.status == ReportStatus.Sent) stringResource(R.string.settings_diag_sent) else null,
                            startAction = { RowIcon(DamailIcons.Send) },
                            endActions = {
                                if (state.sending) InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp)
                            },
                            enabled = !state.sending,
                            onClick = vm::send,
                        )
                        BasicComponent(
                            title = stringResource(R.string.settings_diag_share),
                            startAction = { RowIcon(DamailIcons.Share) },
                            onClick = {
                                scope.launch { ReportActions.share(context, state.text, ReportActions.fileName(report.timeMillis)) }
                            },
                        )
                        BasicComponent(
                            title = stringResource(UiR.string.common_copy),
                            startAction = { RowIcon(DamailIcons.Copy) },
                            onClick = { ReportActions.copy(context, state.text) },
                        )
                        BasicComponent(
                            title = stringResource(R.string.settings_diag_github),
                            startAction = { RowIcon(DamailIcons.OpenInNew) },
                            onClick = { context.openUrl(vm.issueUrl(report)) },
                        )
                        BasicComponent(
                            title = stringResource(UiR.string.common_delete),
                            titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
                            startAction = { RowIcon(DamailIcons.Delete, tint = MiuixTheme.colorScheme.error) },
                            onClick = {
                                vm.delete()
                                pop()
                            },
                        )
                    }
                }
                item(key = "text", contentType = "card") {
                    SettingsCard {
                        Text(
                            text = state.text,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
                // Inside the `if`: an end item that exists before the report loads would anchor the scroll position to the bottom.
                item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

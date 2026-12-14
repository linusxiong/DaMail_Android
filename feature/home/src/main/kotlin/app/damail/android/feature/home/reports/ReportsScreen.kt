package app.damail.android.feature.home.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.ReportKind
import app.damail.android.core.model.ReportSummary
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.home.R
import app.damail.android.feature.home.common.InlineError
import app.damail.android.feature.home.common.InlineLoading
import app.damail.android.feature.home.common.PageMargin
import app.damail.android.feature.home.common.PullRefresh
import app.damail.android.feature.home.common.WithSnackbar
import app.damail.android.feature.home.common.rememberListPadding
import app.damail.android.feature.home.common.rememberOpen
import app.damail.android.feature.home.common.rememberSnackbarState
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

@Composable
internal fun ReportsScreen() {
    val vm = graphViewModel { ReportsViewModel(it.reportsRepository()) }
    val state by vm.state.collectAsStateWithLifecycle()
    ReportsContent(
        state = state,
        onKind = vm::selectKind,
        onRefresh = vm::refreshNow,
        onRetry = vm::refresh,
        onGenerate = vm::generate,
        onNoticeShown = vm::noticeShown,
        onOpen = rememberOpen(),
    )
}

@Composable
internal fun ReportsContent(
    state: ReportsUiState,
    onKind: (ReportKind?) -> Unit,
    onRefresh: suspend () -> Unit,
    onRetry: () -> Unit,
    onGenerate: (ReportKind, Boolean) -> Unit,
    onNoticeShown: () -> Unit,
    onOpen: (Route) -> Unit,
) {
    var showGenerate by remember { mutableStateOf(false) }
    val snackbars = rememberSnackbarState()
    val notice = state.notice
    val failure = (notice as? ReportsNotice.Failed)?.error?.userMessage()
    LaunchedEffect(notice) {
        when (notice) {
            is ReportsNotice.Generated -> {
                showGenerate = false
                onNoticeShown()
                onOpen(Route.Report(notice.id))
            }

            is ReportsNotice.Failed -> {
                onNoticeShown()
                snackbars.showSnackbar(failure.orEmpty())
            }

            null -> Unit
        }
    }
    PageScaffold(
        title = stringResource(R.string.home_reports_title),
        onBack = rememberPop(),
        actions = {
            IconButton(onClick = { showGenerate = true }, modifier = Modifier.padding(end = 12.dp)) {
                Icon(DamailIcons.Add, contentDescription = stringResource(R.string.home_generate))
            }
        },
    ) { padding ->
        WithSnackbar(snackbars, padding) {
            PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
                val kinds = listOf<ReportKind?>(null, ReportKind.Daily, ReportKind.Weekly)
                val labels =
                    listOf(stringResource(R.string.home_all), stringResource(R.string.home_daily), stringResource(R.string.home_weekly))
                val received = stringResource(R.string.home_received_n)
                LazyColumn(contentPadding = rememberListPadding(padding)) {
                    item(key = "kind", contentType = "tabs") {
                        TabRowWithContour(
                            tabs = labels,
                            selectedTabIndex = kinds.indexOf(state.kind),
                            onTabSelected = { onKind(kinds[it]) },
                            modifier = Modifier.padding(horizontal = PageMargin, vertical = 8.dp),
                        )
                    }
                    val reports = state.reports
                    when {
                        state.loading -> item(key = "loading", contentType = "loading") { InlineLoading() }

                        reports == null -> item(key = "error", contentType = "error") {
                            InlineError(state.error?.userMessage().orEmpty(), onRetry)
                        }

                        reports.isEmpty() ->
                            item(key = "empty", contentType = "empty") {
                                Column(
                                    Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.home_reports_empty),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    TextButton(stringResource(R.string.home_generate_now), { showGenerate = true })
                                }
                            }

                        else ->
                            items(reports, key = { it.id }, contentType = { "report" }) { report ->
                                ReportRow(report, received, onOpen)
                            }
                    }
                }
            }
        }
    }
    GenerateDialog(show = showGenerate, generating = state.generating, onDismiss = { showGenerate = false }, onGenerate = onGenerate)
}

@Composable
private fun ReportRow(report: ReportSummary, receivedLabel: String, onOpen: (Route) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 4.dp)) {
        ArrowPreference(
            title = report.title,
            summary = receivedLabel.format(report.received),
            onClick = { onOpen(Route.Report(report.id)) },
        )
    }
}

/** Kind (daily/weekly) and period (the last full one or the one in progress). */
@Composable
private fun GenerateDialog(show: Boolean, generating: Boolean, onDismiss: () -> Unit, onGenerate: (ReportKind, Boolean) -> Unit) {
    var kind by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(0) }
    val daily = kind == 0
    OverlayDialog(
        show = show,
        title = stringResource(R.string.home_generate),
        onDismissRequest = { if (!generating) onDismiss() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TabRowWithContour(
                tabs = listOf(stringResource(R.string.home_daily), stringResource(R.string.home_weekly)),
                selectedTabIndex = kind,
                onTabSelected = { kind = it },
            )
            TabRowWithContour(
                tabs =
                if (daily) {
                    listOf(stringResource(R.string.home_yesterday), stringResource(R.string.home_today))
                } else {
                    listOf(stringResource(R.string.home_last_week), stringResource(R.string.home_this_week))
                },
                selectedTabIndex = current,
                onTabSelected = { current = it },
            )
            Row {
                TextButton(stringResource(UiR.string.common_cancel), onDismiss, Modifier.weight(1f), enabled = !generating)
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(if (generating) R.string.home_generating else R.string.home_generate_ok),
                    onClick = { onGenerate(if (daily) ReportKind.Daily else ReportKind.Weekly, current == 1) },
                    modifier = Modifier.weight(1f),
                    enabled = !generating,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

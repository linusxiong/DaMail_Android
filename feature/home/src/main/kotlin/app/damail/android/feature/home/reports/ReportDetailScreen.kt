package app.damail.android.feature.home.reports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.AnalyticsPoint
import app.damail.android.core.model.MailView
import app.damail.android.core.model.Report
import app.damail.android.core.model.ReportItem
import app.damail.android.core.model.ReportKind
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.home.R
import app.damail.android.feature.home.analytics.SentColor
import app.damail.android.feature.home.analytics.TrendChart
import app.damail.android.feature.home.analytics.deltaText
import app.damail.android.feature.home.common.BarEntry
import app.damail.android.feature.home.common.BarList
import app.damail.android.feature.home.common.LegendDot
import app.damail.android.feature.home.common.PullRefresh
import app.damail.android.feature.home.common.Section
import app.damail.android.feature.home.common.SummaryText
import app.damail.android.feature.home.common.Tile
import app.damail.android.feature.home.common.TileGrid
import app.damail.android.feature.home.common.WithSnackbar
import app.damail.android.feature.home.common.deltaOf
import app.damail.android.feature.home.common.rememberListPadding
import app.damail.android.feature.home.common.rememberNumberFormat
import app.damail.android.feature.home.common.rememberOpen
import app.damail.android.feature.home.common.rememberSnackbarState
import app.damail.android.feature.home.overview.BillRows
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import app.damail.android.core.ui.R as UiR

@Composable
internal fun ReportDetailScreen(id: Long) {
    val vm = graphViewModel(key = "report-$id") { ReportDetailViewModel(it.reportsRepository(), id) }
    val state by vm.state.collectAsStateWithLifecycle()
    ReportDetailContent(
        state = state,
        onRefresh = vm::refreshNow,
        onRetry = vm::refresh,
        onDelete = vm::delete,
        onErrorShown = vm::errorShown,
        onOpen = rememberOpen(),
    )
}

@Composable
internal fun ReportDetailContent(
    state: ReportDetailUiState,
    onRefresh: suspend () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onErrorShown: () -> Unit,
    onOpen: (Route) -> Unit,
) {
    val pop = rememberPop()
    var confirmDelete by remember { mutableStateOf(false) }
    val snackbars = rememberSnackbarState()
    val deleteFailure = state.deleteError?.userMessage()
    LaunchedEffect(state.deleted) { if (state.deleted) pop() }
    LaunchedEffect(state.deleteError) {
        if (state.deleteError != null) {
            onErrorShown()
            snackbars.showSnackbar(deleteFailure.orEmpty())
        }
    }
    val report = state.report
    PageScaffold(
        title = report?.title ?: stringResource(R.string.home_report_title),
        subtitle = report?.let { generatedLine(it) }.orEmpty(),
        onBack = pop,
        actions = {
            if (report != null) {
                IconButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(end = 12.dp)) {
                    Icon(DamailIcons.Delete, contentDescription = stringResource(R.string.home_delete_report))
                }
            }
        },
    ) { padding ->
        WithSnackbar(snackbars, padding) {
            when {
                state.loading -> LoadingState(Modifier.padding(padding))

                report == null -> ErrorState(state.error?.userMessage().orEmpty(), onRetry, Modifier.padding(padding))

                else ->
                    PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
                        LazyColumn(contentPadding = rememberListPadding(padding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            reportSections(report, onOpen)
                        }
                    }
            }
        }
    }
    OverlayDialog(show = confirmDelete, title = stringResource(R.string.home_delete_title), onDismissRequest = { confirmDelete = false }) {
        Row {
            TextButton(stringResource(UiR.string.common_cancel), { confirmDelete = false }, Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(UiR.string.common_delete),
                onClick = {
                    confirmDelete = false
                    onDelete()
                },
                modifier = Modifier.weight(1f),
                enabled = !state.deleting,
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun generatedLine(report: Report): String {
    val generated = stringResource(R.string.home_generated_at, Dates.full(report.createdAt))
    val until = Dates.parse(report.data.until)
    val end = Dates.parse(report.periodEnd)
    return if (until != null && end != null && until.isBefore(end)) {
        generated + " · " + stringResource(R.string.home_partial, Dates.short(report.data.until))
    } else {
        generated
    }
}

private fun LazyListScope.reportSections(report: Report, onOpen: (Route) -> Unit) {
    val d = report.data
    if (report.summary != null || report.summaryError != null) {
        item(key = "brief", contentType = "section") {
            Section(stringResource(R.string.home_ai_brief)) {
                if (report.summary != null) {
                    SummaryText(report.summary.orEmpty(), Modifier.padding(16.dp))
                } else {
                    Text(
                        stringResource(R.string.home_ai_brief_failed, report.summaryError.orEmpty()),
                        Modifier.padding(16.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
    item(key = "tiles", contentType = "tiles") {
        val numbers = rememberNumberFormat()
        val flat = stringResource(R.string.home_flat)
        val neutral = MiuixTheme.colorScheme.onSurfaceVariantSummary
        val previous = stringResource(if (report.kind == ReportKind.Weekly) R.string.home_vs_last_week else R.string.home_vs_yesterday)
        TileGrid(
            listOf(
                Tile(
                    "received",
                    stringResource(R.string.home_received),
                    numbers.format(d.received),
                    footnote = "$previous ${deltaText(deltaOf(d.received, d.receivedPrev), numbers::format, flat)}",
                    footnoteColor = neutral,
                ),
                Tile("sent", stringResource(R.string.home_sent), numbers.format(d.sent)),
                Tile("important", stringResource(R.string.home_important), numbers.format(d.important.size)),
                Tile("needs-reply", stringResource(R.string.home_to_reply), numbers.format(d.needsReply.size)),
                Tile("unread", stringResource(R.string.home_inbox_unread), numbers.format(d.unreadNow)),
            ),
            Modifier.padding(vertical = 8.dp),
        )
    }
    if (report.kind == ReportKind.Weekly && d.byDay.size > 1) {
        item(key = "by-day", contentType = "section") {
            val points = remember(d.byDay) { d.byDay.map { AnalyticsPoint(it.date, it.received, it.sent) } }
            Section(stringResource(R.string.home_daily_volume)) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    LegendDot(MiuixTheme.colorScheme.primary, stringResource(R.string.home_received))
                    LegendDot(SentColor, stringResource(R.string.home_sent))
                }
                TrendChart(points, "day", Modifier.padding(8.dp))
            }
        }
    }
    item(key = "needs-reply", contentType = "section") {
        Section(titleWithCount(R.string.home_needs_reply, d.needsReply.size)) {
            ItemRows(d.needsReply, stringResource(R.string.home_needs_reply_empty), onOpen)
        }
    }
    item(key = "important", contentType = "section") {
        Section(titleWithCount(R.string.home_important_card, d.important.size)) {
            ItemRows(d.important, stringResource(R.string.home_report_important_empty), onOpen)
        }
    }
    if (d.bills.isNotEmpty()) {
        item(key = "bills", contentType = "section") {
            Section(stringResource(R.string.home_bills_title)) { BillRows(d.bills, remember { LocalDate.now() }, onOpen) }
        }
    }
    if (d.byCategory.isNotEmpty()) {
        item(key = "categories", contentType = "section") {
            val unanalyzed = stringResource(R.string.home_unanalyzed)
            Section(stringResource(R.string.home_categories)) {
                BarList(
                    d.byCategory.map {
                        BarEntry(
                            it.category,
                            if (it.category ==
                                "unanalyzed"
                            ) {
                                unanalyzed
                            } else {
                                it.label.ifBlank { it.category }
                            },
                            it.count,
                        )
                    },
                    total = d.analyzed.takeIf { it > 0 },
                )
            }
        }
    }
    if (d.topSenders.isNotEmpty()) {
        item(key = "senders", contentType = "section") {
            Section(stringResource(R.string.home_top_senders)) {
                BarList(
                    d.topSenders.map { s ->
                        BarEntry(
                            s.address,
                            s.name.ifBlank { s.address },
                            s.count,
                            detail = s.address,
                            onClick = { onOpen(Route.Search(MailFilter(MailView.All, query = "from:${s.address}"))) },
                        )
                    },
                )
            }
        }
    }
    if (d.byAccount.isNotEmpty()) {
        item(key = "accounts", contentType = "section") {
            Section(stringResource(R.string.home_received_per_account)) {
                BarList(d.byAccount.map { BarEntry(it.accountId.toString(), it.name.ifBlank { it.email }, it.received, detail = it.email) })
            }
        }
    }
    item(key = "footnote", contentType = "footnote") {
        Text(
            stringResource(R.string.home_report_footnote, d.verificationCount, d.drafts.sent, d.drafts.failed, d.drafts.pending),
            Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun titleWithCount(titleRes: Int, count: Int): String {
    val title = stringResource(titleRes)
    return if (count > 0) "$title · $count" else title
}

@Composable
private fun ItemRows(items: List<ReportItem>, empty: String, onOpen: (Route) -> Unit) {
    if (items.isEmpty()) {
        Text(empty, Modifier.padding(16.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        return
    }
    val noSubject = stringResource(R.string.home_no_subject)
    Column {
        items.forEach { item ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(Route.Thread(item.threadId)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.subject.ifBlank { noSubject },
                        Modifier.weight(1f),
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        Dates.short(item.date),
                        Modifier.padding(start = 8.dp),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Text(
                    if (item.summary.isNullOrBlank()) item.from else "${item.from} · ${item.summary}",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

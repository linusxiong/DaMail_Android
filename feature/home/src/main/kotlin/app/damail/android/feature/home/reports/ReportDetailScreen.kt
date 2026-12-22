package app.damail.android.feature.home.reports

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.AnalyticsPoint
import app.damail.android.core.model.MailView
import app.damail.android.core.model.Report
import app.damail.android.core.model.ReportKind
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.PullRefresh
import app.damail.android.core.ui.component.groupColor
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.home.R
import app.damail.android.feature.home.analytics.ChartLabelPadding
import app.damail.android.feature.home.analytics.TrendChart
import app.damail.android.feature.home.analytics.TrendLegend
import app.damail.android.feature.home.analytics.deltaText
import app.damail.android.feature.home.common.BarEntry
import app.damail.android.feature.home.common.BarList
import app.damail.android.feature.home.common.BillRows
import app.damail.android.feature.home.common.ReportItemRows
import app.damail.android.feature.home.common.SummaryText
import app.damail.android.feature.home.common.WithSnackbar
import app.damail.android.feature.home.common.deltaOf
import app.damail.android.feature.home.common.rememberListPadding
import app.damail.android.feature.home.common.rememberNumberFormat
import app.damail.android.feature.home.common.rememberOpen
import app.damail.android.feature.home.common.rememberSnackbarState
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
        // Reads like a mail: the title is part of the page, the bar only names the kind.
        title =
        stringResource(
            when (report?.kind) {
                ReportKind.Daily -> R.string.home_daily
                ReportKind.Weekly -> R.string.home_weekly
                null -> R.string.home_report_title
            },
        ),
        onBack = pop,
        largeTitle = false,
        style = PageStyle.Plain,
        actions = {
            if (report != null) {
                IconButton(onClick = { confirmDelete = true }) {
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
                        LazyColumn(contentPadding = rememberListPadding(padding)) {
                            reportSections(report, onOpen)
                        }
                    }
            }
        }
    }
    OverlayDialog(
        show = confirmDelete,
        backgroundColor = groupColor(),
        title = stringResource(
            R.string.home_delete_title,
        ),
        onDismissRequest = {
            confirmDelete =
                false
        },
    ) {
        Row {
            TextButton(stringResource(UiR.string.common_cancel), { confirmDelete = false }, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            TextButton(
                text = stringResource(UiR.string.common_delete),
                onClick = {
                    confirmDelete = false
                    onDelete()
                },
                modifier = Modifier.weight(1f),
                enabled = !state.deleting,
                colors = ButtonDefaults.textButtonColorsPrimary(color = MiuixTheme.colorScheme.error),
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
    item(key = "head", contentType = "head") {
        Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 2.dp, bottom = 14.dp)) {
            Text(
                report.title,
                Modifier.semantics { heading() },
                fontSize = 24.sp,
                lineHeight = 31.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                generatedLine(report),
                Modifier.padding(top = 4.dp),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
    if (report.summary != null || report.summaryError != null) {
        item(key = "brief", contentType = "brief") {
            val failed = report.summary == null
            SummaryText(
                report.summary ?: stringResource(R.string.home_ai_brief_failed, report.summaryError.orEmpty()),
                Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = 18.dp),
                color = if (failed) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface,
            )
        }
    }
    item(key = "facts", contentType = "facts") {
        val numbers = rememberNumberFormat()
        val flat = stringResource(R.string.home_flat)
        val previous = stringResource(if (report.kind == ReportKind.Weekly) R.string.home_vs_last_week else R.string.home_vs_yesterday)
        Column(Modifier.topLine()) {
            Fact(
                stringResource(R.string.home_received),
                numbers.format(d.received),
                note = "$previous ${deltaText(deltaOf(d.received, d.receivedPrev), numbers::format, flat)}",
            )
            Fact(stringResource(R.string.home_sent), numbers.format(d.sent))
            Fact(stringResource(R.string.home_important), numbers.format(d.important.size))
            Fact(stringResource(R.string.home_to_reply), numbers.format(d.needsReply.size))
            Fact(stringResource(R.string.home_inbox_unread), numbers.format(d.unreadNow))
        }
    }
    if (report.kind == ReportKind.Weekly && d.byDay.size > 1) {
        item(key = "by-day", contentType = "chart") {
            val points = remember(d.byDay) { d.byDay.map { AnalyticsPoint(it.date, it.received, it.sent) } }
            SectionTitle(stringResource(R.string.home_daily_volume))
            TrendLegend(Modifier.padding(horizontal = PageMargin))
            TrendChart(points, "day", Modifier.padding(start = PageMargin - ChartLabelPadding, end = PageMargin, top = 10.dp))
        }
    }
    item(key = "needs-reply", contentType = "mail") {
        SectionTitle(stringResource(R.string.home_needs_reply), d.needsReply.size)
        ReportItemRows(d.needsReply, stringResource(R.string.home_needs_reply_empty), PageMargin, onOpen)
    }
    item(key = "important", contentType = "mail") {
        SectionTitle(stringResource(R.string.home_important_card), d.important.size)
        ReportItemRows(d.important, stringResource(R.string.home_report_important_empty), PageMargin, onOpen)
    }
    if (d.bills.isNotEmpty()) {
        item(key = "bills", contentType = "bills") {
            SectionTitle(stringResource(R.string.home_bills_title))
            BillRows(d.bills, remember { LocalDate.now() }, onOpen, inset = PageMargin)
        }
    }
    if (d.byCategory.isNotEmpty()) {
        item(key = "categories", contentType = "ranking") {
            val unanalyzed = stringResource(R.string.home_unanalyzed)
            SectionTitle(stringResource(R.string.home_categories))
            BarList(
                d.byCategory.map {
                    BarEntry(it.category, if (it.category == "unanalyzed") unanalyzed else it.label.ifBlank { it.category }, it.count)
                },
                total = d.analyzed.takeIf { it > 0 },
                inset = PageMargin,
            )
        }
    }
    if (d.topSenders.isNotEmpty()) {
        item(key = "senders", contentType = "ranking") {
            SectionTitle(stringResource(R.string.home_top_senders))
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
                inset = PageMargin,
            )
        }
    }
    if (d.byAccount.isNotEmpty()) {
        item(key = "accounts", contentType = "ranking") {
            SectionTitle(stringResource(R.string.home_received_per_account))
            BarList(
                d.byAccount.map { BarEntry(it.accountId.toString(), it.name.ifBlank { it.email }, it.received, detail = it.email) },
                inset = PageMargin,
            )
        }
    }
    item(key = "footnote", contentType = "footnote") {
        Text(
            stringResource(R.string.home_report_footnote, d.verificationCount, d.drafts.sent, d.drafts.failed, d.drafts.pending),
            Modifier.padding(horizontal = PageMargin, vertical = 16.dp),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/** Title of one part of the report, with the number of mails in it. */
@Composable
private fun SectionTitle(text: String, count: Int = 0) {
    Row(
        Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = 28.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            Modifier.weight(1f).semantics { heading() },
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count > 0) Text(count.toString(), fontSize = 17.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

/** One number of the report: label, change against the previous period, value; a hairline below. */
@Composable
private fun Fact(label: String, value: String, note: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .rowDivider(start = PageMargin, end = PageMargin)
            .padding(horizontal = PageMargin, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp)
        if (note != null) {
            Text(
                note,
                Modifier.padding(end = 12.dp),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
        Text(value, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Hairline above the first fact, between the margins. */
@Composable
private fun Modifier.topLine(): Modifier {
    val color = MiuixTheme.colorScheme.dividerLine
    return drawBehind {
        drawLine(color, Offset(PageMargin.toPx(), 0f), Offset(size.width - PageMargin.toPx(), 0f), strokeWidth = 0.5.dp.toPx())
    }
}

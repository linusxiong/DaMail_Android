package app.damail.android.feature.home.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.Analytics
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.home.R
import app.damail.android.feature.home.common.BarEntry
import app.damail.android.feature.home.common.BarList
import app.damail.android.feature.home.common.Delta
import app.damail.android.feature.home.common.InlineError
import app.damail.android.feature.home.common.InlineLoading
import app.damail.android.feature.home.common.LegendDot
import app.damail.android.feature.home.common.PageMargin
import app.damail.android.feature.home.common.PullRefresh
import app.damail.android.feature.home.common.Section
import app.damail.android.feature.home.common.Tile
import app.damail.android.feature.home.common.TileGrid
import app.damail.android.feature.home.common.deltaOf
import app.damail.android.feature.home.common.rememberListPadding
import app.damail.android.feature.home.common.rememberNumberFormat
import app.damail.android.feature.home.common.rememberOpen
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

@Composable
internal fun AnalyticsScreen() {
    val vm = graphViewModel { AnalyticsViewModel(it.analyticsRepository()) }
    val state by vm.state.collectAsStateWithLifecycle()
    AnalyticsContent(state, onRange = vm::selectRange, onRefresh = vm::refreshNow, onRetry = vm::retry, onOpen = rememberOpen())
}

@Composable
internal fun AnalyticsContent(
    state: AnalyticsUiState,
    onRange: (Int) -> Unit,
    onRefresh: suspend () -> Unit,
    onRetry: () -> Unit,
    onOpen: (Route) -> Unit,
) {
    PageScaffold(title = stringResource(R.string.home_stats_title), onBack = rememberPop()) { padding ->
        PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
            val ranges = AnalyticsRepository.Ranges
            val labels =
                listOf(
                    stringResource(R.string.home_range_7),
                    stringResource(R.string.home_range_30),
                    stringResource(R.string.home_range_90),
                    stringResource(R.string.home_range_365),
                )
            val analytics = state.analytics
            LazyColumn(contentPadding = rememberListPadding(padding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item(key = "range", contentType = "range") {
                    TabRowWithContour(
                        tabs = labels,
                        selectedTabIndex = ranges.indexOf(state.days).coerceAtLeast(0),
                        onTabSelected = { onRange(ranges[it]) },
                        modifier = Modifier.padding(horizontal = PageMargin, vertical = 8.dp),
                    )
                }
                when {
                    state.loading -> item(key = "loading", contentType = "loading") { InlineLoading() }

                    analytics == null -> item(key = "error", contentType = "error") {
                        InlineError(state.error?.userMessage().orEmpty(), onRetry)
                    }

                    else -> analyticsSections(analytics, onOpen)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.analyticsSections(a: Analytics, onOpen: (Route) -> Unit) {
    item(key = "totals", contentType = "tiles") { TotalsTiles(a) }
    item(key = "trend", contentType = "section") { TrendSection(a) }
    item(key = "hours", contentType = "section") { HoursSection(a) }
    item(key = "backlog", contentType = "section") {
        Section(stringResource(R.string.home_backlog)) {
            val b = a.backlog
            BarList(
                listOf(
                    BarEntry("d1", stringResource(R.string.home_backlog_d1), b.d1),
                    BarEntry("d7", stringResource(R.string.home_backlog_d7), b.d7),
                    BarEntry("d30", stringResource(R.string.home_backlog_d30), b.d30),
                    BarEntry("older", stringResource(R.string.home_backlog_older), b.older),
                ),
            )
        }
    }
    if (a.categories.isNotEmpty()) {
        item(key = "categories", contentType = "section") {
            val unanalyzed = stringResource(R.string.home_unanalyzed)
            Section(stringResource(R.string.home_categories)) {
                BarList(
                    entries =
                    a.categories.map { c ->
                        val label = if (c.category == "unanalyzed") unanalyzed else c.label.ifBlank { c.category }
                        BarEntry(
                            key = c.category,
                            label = label,
                            value = c.count,
                            detail = stringResource(R.string.home_unread_n, c.unread),
                            onClick =
                            if (c.category == "unanalyzed") {
                                null
                            } else {
                                { onOpen(Route.Mailbox(MailFilter(MailView.All, query = "category:${c.category}", title = label))) }
                            },
                        )
                    },
                    total = a.totals.received,
                )
            }
        }
    }
    if (a.senders.isNotEmpty()) {
        item(key = "senders", contentType = "section") {
            Section(stringResource(R.string.home_top_senders)) {
                BarList(
                    a.senders.map { s ->
                        BarEntry(
                            key = s.address,
                            label = s.name.ifBlank { s.address },
                            value = s.count,
                            detail = stringResource(R.string.home_sender_detail, s.address, s.unread, Dates.short(s.last)),
                            onClick = { onOpen(Route.Search(MailFilter(MailView.All, query = "from:${s.address}"))) },
                        )
                    },
                )
            }
        }
    }
    if (a.domains.isNotEmpty()) {
        item(key = "domains", contentType = "section") {
            Section(stringResource(R.string.home_domains)) {
                BarList(a.domains.map { BarEntry(it.domain, it.domain, it.count) })
            }
        }
    }
    if (a.accounts.isNotEmpty()) {
        item(key = "accounts", contentType = "section") {
            Section(stringResource(R.string.home_accounts)) {
                BarList(
                    a.accounts.map { x ->
                        BarEntry(
                            key = x.accountId.toString(),
                            label = x.name.ifBlank { x.email },
                            value = x.received,
                            detail = stringResource(R.string.home_account_detail, x.email, x.received, x.sent),
                            onClick = {
                                onOpen(
                                    Route.Mailbox(
                                        MailFilter(
                                            MailView.Inbox,
                                            accountId = x.accountId,
                                            title = x.name.ifBlank {
                                                x.email
                                            },
                                        ),
                                    ),
                                )
                            },
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun TotalsTiles(a: Analytics) {
    val numbers = rememberNumberFormat()
    val t = a.totals
    // The one-year range has no comparable previous period, so no change is shown.
    val compare = a.days != 365
    val neutral = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val flat = stringResource(R.string.home_flat)
    fun change(value: Int, previous: Int): String? = if (compare) deltaText(deltaOf(value, previous), numbers::format, flat) else null
    val tiles =
        listOf(
            Tile(
                "received",
                stringResource(R.string.home_received),
                numbers.format(t.received),
                footnote = change(t.received, t.receivedPrev),
                footnoteColor = neutral,
            ),
            Tile(
                "sent",
                stringResource(R.string.home_sent),
                numbers.format(t.sent),
                footnote = change(t.sent, t.sentPrev),
                footnoteColor = neutral,
            ),
            Tile("average", stringResource(R.string.home_daily_average), ChartData.dailyAverage(t.received, a.days).toString()),
            Tile("senders", stringResource(R.string.home_senders), numbers.format(t.senders)),
            Tile(
                "reply-rate",
                stringResource(R.string.home_reply_rate),
                "${ChartData.replyRate(t.needsReply, t.replied)}%",
                footnote = stringResource(R.string.home_reply_rate_detail, t.needsReply, t.replied),
            ),
            Tile("unread", stringResource(R.string.home_inbox_unread), numbers.format(a.backlog.total)),
        )
    TileGrid(tiles, Modifier.padding(vertical = 8.dp))
}

/** "↑ 12 (30%)", "↓ 3", or the localized "no change". */
internal fun deltaText(delta: Delta, format: (Int) -> String, flat: String): String = when (delta) {
    Delta.Flat -> flat
    is Delta.Up -> "↑ ${format(delta.amount)}" + (delta.percent?.let { " ($it%)" } ?: "")
    is Delta.Down -> "↓ ${format(delta.amount)}" + (delta.percent?.let { " ($it%)" } ?: "")
}

@Composable
private fun TrendSection(a: Analytics) {
    Section(stringResource(if (a.bucket == "week") R.string.home_weekly_volume else R.string.home_daily_volume)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendDot(MiuixTheme.colorScheme.primary, stringResource(R.string.home_received))
            LegendDot(SentColor, stringResource(R.string.home_sent))
        }
        TrendChart(a.series, a.bucket, Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
    }
}

@Composable
private fun HoursSection(a: Analytics) {
    val locale = remember { Locale.getDefault() }
    val grid = remember(a.heatmap) { ChartData.heatmapGrid(a.heatmap) }
    val rowLabels = remember(locale) { List(grid.size) { ChartData.weekdayName(ChartData.weekdayOfRow(it), locale) } }
    val selected = remember { mutableIntStateOf(-1) }
    Section(stringResource(R.string.home_hours)) {
        Heatmap(
            grid = grid,
            rowLabels = rowLabels,
            selected = selected,
            onSelect = { cell -> selected.intValue = if (cell == selected.intValue) -1 else cell },
            modifier = Modifier.padding(16.dp),
        )
        val cell = selected.intValue
        val detail =
            if (cell >= 0) {
                val row = cell / ChartData.HOURS
                val hour = cell % ChartData.HOURS
                stringResource(R.string.home_heat_cell, rowLabels[row], hour, hour + 1, grid[row][hour])
            } else {
                ""
            }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(detail, Modifier.weight(1f), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, minLines = 1)
            HeatLegend(stringResource(R.string.home_less), stringResource(R.string.home_more))
        }
    }
}

package app.damail.android.feature.home.overview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.model.MailView
import app.damail.android.core.model.OverviewReport
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupHeader
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PullRefresh
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.home.R
import app.damail.android.feature.home.common.BillRows
import app.damail.android.feature.home.common.DayPart
import app.damail.android.feature.home.common.HeaderAction
import app.damail.android.feature.home.common.RowDate
import app.damail.android.feature.home.common.SummaryText
import app.damail.android.feature.home.common.ThreadRows
import app.damail.android.feature.home.common.Tile
import app.damail.android.feature.home.common.TileGrid
import app.damail.android.feature.home.common.dateLine
import app.damail.android.feature.home.common.dayPartOf
import app.damail.android.feature.home.common.isPast
import app.damail.android.feature.home.common.rememberListPadding
import app.damail.android.feature.home.common.rememberNumberFormat
import app.damail.android.feature.home.common.rememberOpen
import kotlinx.coroutines.flow.map
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.LocalTime
import app.damail.android.core.ui.R as UiR

/** Overview tab root: greeting, counters, short lists, latest report and quick entries. */
@Composable
internal fun OverviewTab(bottomInset: Dp) {
    val vm =
        graphViewModel { graph ->
            OverviewViewModel(
                repository = graph.overviewRepository(),
                username = graph.session.state.map { (it as? SessionState.SignedIn)?.session?.username.orEmpty() },
                events = graph.liveEvents.events,
            )
        }
    val state by vm.state.collectAsStateWithLifecycle()
    OverviewScreen(
        state = state,
        bottomInset = bottomInset,
        onRefresh = vm::refreshNow,
        onRetry = vm::refresh,
        onOpen = rememberOpen(),
    )
}

@Composable
internal fun OverviewScreen(
    state: OverviewUiState,
    bottomInset: Dp,
    onRefresh: suspend () -> Unit,
    onRetry: () -> Unit,
    onOpen: (Route) -> Unit,
) {
    val greeting =
        when (dayPartOf(remember { LocalTime.now().hour })) {
            DayPart.LateNight -> stringResource(R.string.home_greeting_late_night)
            DayPart.Morning -> stringResource(R.string.home_greeting_morning)
            DayPart.Noon -> stringResource(R.string.home_greeting_noon)
            DayPart.Afternoon -> stringResource(R.string.home_greeting_afternoon)
            DayPart.Evening -> stringResource(R.string.home_greeting_evening)
        }
    val today = remember { LocalDate.now() }
    PageScaffold(
        title = greeting,
        // Date only: usernames are often full addresses and would not fit.
        subtitle = remember(today) { dateLine(today) },
        onBack = null,
        bottomInset = bottomInset,
    ) { padding ->
        when {
            !state.hasData && state.error != null -> ErrorState(state.error.userMessage(), onRetry, Modifier.padding(padding))

            !state.hasData -> LoadingState(Modifier.padding(padding))

            else ->
                PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
                    OverviewList(state, today, rememberListPadding(padding), onRetry, onOpen)
                }
        }
    }
}

@Composable
private fun OverviewList(state: OverviewUiState, today: LocalDate, padding: PaddingValues, onRetry: () -> Unit, onOpen: (Route) -> Unit) {
    val overview = state.overview
    val tiles = overviewTiles(state, onOpen)
    val broken = state.brokenAccounts
    val report = overview?.dailyReport
    val bills = remember(report, today) { report?.bills.orEmpty().filter { !isPast(it.dueDate, today) } }
    val needsReplyTitle = stringResource(R.string.home_needs_reply)
    val importantTitle = stringResource(R.string.home_important_unread)
    val listState = rememberLazyListState()
    ScrollToTopOnTabReselect(listState)
    LazyColumn(state = listState, contentPadding = padding) {
        // Always there, empty or not: a list keeps its first row in place, so a row added above it would be behind the title.
        item(key = "alerts", contentType = "alerts") {
            if (state.error != null || broken.isNotEmpty()) Alerts(state.error?.userMessage(), broken, onRetry, onOpen)
        }
        item(key = "tiles", contentType = "tiles") { TileGrid(tiles) }
        if (report?.summary != null) {
            item(key = "summary", contentType = "summary") { TodaySummary(report, onOpen) }
        }
        // Without a loaded overview the lists would read as "nothing to do", which is not known yet.
        if (overview != null) {
            item(key = "needs-reply", contentType = "threads") {
                GroupHeader(needsReplyTitle) {
                    HeaderAction(stringResource(R.string.home_all)) {
                        onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = NEEDS_REPLY_QUERY, title = needsReplyTitle)))
                    }
                }
                GroupCard { ThreadRows(overview.needsReply, stringResource(R.string.home_needs_reply_empty), onOpen) }
            }
            item(key = "important", contentType = "threads") {
                GroupHeader(importantTitle) {
                    HeaderAction(stringResource(R.string.home_all)) {
                        onOpen(Route.Mailbox(MailFilter(MailView.Important, query = "is:unread", title = importantTitle)))
                    }
                }
                GroupCard { ThreadRows(overview.important, stringResource(R.string.home_important_empty), onOpen) }
            }
        }
        if (bills.isNotEmpty()) {
            item(key = "bills", contentType = "bills") {
                GroupHeader(stringResource(R.string.home_bills))
                GroupCard { BillRows(bills, today, onOpen) }
            }
        }
        item(key = "entries", contentType = "entries") { Entries(state, onOpen) }
    }
}

/** What needs fixing: a failed refresh (tap to retry) and mailboxes that do not sync (tap to manage them). */
@Composable
private fun Alerts(refreshError: String?, broken: List<String>, onRetry: () -> Unit, onOpen: (Route) -> Unit) {
    val error = MiuixTheme.colorScheme.error
    GroupCard(Modifier.padding(bottom = 12.dp)) {
        if (refreshError != null) {
            GroupRow(
                title = refreshError,
                icon = DamailIcons.Warning,
                iconTint = error,
                value = stringResource(UiR.string.common_retry),
                valueColor = MiuixTheme.colorScheme.primary,
                divider = broken.isNotEmpty(),
                onClick = onRetry,
            )
        }
        if (broken.isNotEmpty()) {
            GroupRow(
                title = stringResource(R.string.home_sync_error, broken.joinToString(", ")),
                icon = DamailIcons.Warning,
                iconTint = error,
                chevron = true,
                divider = false,
                onClick = { onOpen(Route.Mailboxes) },
            )
        }
    }
}

/** The AI brief of the latest daily report; the whole card opens the report. */
@Composable
private fun TodaySummary(report: OverviewReport, onOpen: (Route) -> Unit) {
    GroupCard(Modifier.padding(top = 12.dp)) {
        Column(Modifier.clickable(role = Role.Button) { onOpen(Route.Report(report.id)) }) {
            Row(
                Modifier.fillMaxWidth().padding(start = GroupDefaults.Inset, end = GroupDefaults.Inset, top = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(DamailIcons.Sparkle, contentDescription = null, modifier = Modifier.size(20.dp), tint = AppleColors.Purple)
                Text(
                    stringResource(R.string.home_today_summary),
                    Modifier.weight(1f).padding(start = 6.dp),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                RowDate(Dates.short(report.createdAt))
            }
            SummaryText(
                report.summary.orEmpty(),
                Modifier.padding(start = GroupDefaults.Inset, end = GroupDefaults.Inset, top = 8.dp, bottom = 16.dp),
                maxLines = 8,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            )
        }
    }
}

@Composable
private fun overviewTiles(state: OverviewUiState, onOpen: (Route) -> Unit): List<Tile> {
    val numbers = rememberNumberFormat()
    val stats = state.stats
    val overview = state.overview
    val inboxTitle = stringResource(R.string.home_inbox_unread)
    val todayTitle = stringResource(R.string.home_tile_today)
    val importantTitle = stringResource(R.string.home_important_unread)
    val needsReplyTitle = stringResource(R.string.home_needs_reply)
    fun count(value: Int?) = value?.let(numbers::format) ?: "–"
    val needs = overview?.let { count(it.needsReplyCount) + if (it.needsReplyMore) "+" else "" }
    val pending = overview?.pendingApprovals ?: 0
    val followUps = stats?.followUpsDue ?: 0
    val risky = stats?.riskyUnread ?: 0
    val tiles =
        mutableListOf(
            Tile("inbox", inboxTitle, count(stats?.inboxUnreadTotal), DamailIcons.Inbox, AppleColors.Blue) {
                onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = "is:unread", title = inboxTitle)))
            },
            Tile("today", todayTitle, count(stats?.receivedToday), DamailIcons.Calendar, AppleColors.Teal) {
                onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = "after:today", title = todayTitle)))
            },
            Tile("important", importantTitle, count(stats?.importantUnread), DamailIcons.Important, AppleColors.Red) {
                onOpen(Route.Mailbox(MailFilter(MailView.Important, query = "is:unread", title = importantTitle)))
            },
            Tile("needs-reply", needsReplyTitle, needs ?: "–", DamailIcons.Reply, AppleColors.Purple) {
                onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = NEEDS_REPLY_QUERY, title = needsReplyTitle)))
            },
        )
    if (pending > 0) {
        tiles.add(
            0,
            Tile(
                "pending",
                stringResource(R.string.home_tile_pending),
                count(pending),
                DamailIcons.Draft,
                AppleColors.Green,
                highlight = true,
            ) {
                onOpen(Route.Outbox)
            },
        )
    }
    if (followUps > 0) {
        tiles +=
            Tile("follow-ups", stringResource(R.string.home_tile_follow_ups), count(followUps), DamailIcons.Waiting, AppleColors.Orange) {
                onOpen(Route.Mailbox(MailFilter(MailView.Waiting)))
            }
    }
    if (risky > 0) {
        tiles +=
            Tile("risky", stringResource(R.string.home_tile_risky), count(risky), DamailIcons.Shield, AppleColors.Pink) {
                onOpen(Route.Mailbox(MailFilter(MailView.Risky)))
            }
    }
    return tiles
}

@Composable
private fun Entries(state: OverviewUiState, onOpen: (Route) -> Unit) {
    val numbers = rememberNumberFormat()
    val drafts = state.stats?.draftsTotal ?: 0
    GroupCard(Modifier.padding(top = GroupDefaults.Gap)) {
        GroupRow(
            stringResource(R.string.home_entry_stats),
            icon = DamailIcons.Chart,
            iconBackground = AppleColors.Blue,
            chevron = true,
            onClick = { onOpen(Route.Analytics) },
        )
        GroupRow(
            stringResource(R.string.home_entry_reports),
            icon = DamailIcons.Report,
            iconBackground = AppleColors.Indigo,
            chevron = true,
            onClick = { onOpen(Route.Reports) },
        )
        GroupRow(
            stringResource(R.string.home_entry_subscriptions),
            icon = DamailIcons.Unsubscribe,
            iconBackground = AppleColors.Orange,
            chevron = true,
            onClick = { onOpen(Route.Subscriptions) },
        )
        GroupRow(
            stringResource(R.string.home_entry_contacts),
            icon = DamailIcons.Group,
            iconBackground = AppleColors.Teal,
            chevron = true,
            onClick = { onOpen(Route.Contacts) },
        )
        GroupRow(
            stringResource(R.string.home_entry_outbox),
            icon = DamailIcons.Outbox,
            iconBackground = AppleColors.Green,
            value = drafts.takeIf { it > 0 }?.let(numbers::format),
            chevron = true,
            divider = false,
            onClick = { onOpen(Route.Outbox) },
        )
    }
}

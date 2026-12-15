package app.damail.android.feature.home.overview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.model.MailView
import app.damail.android.core.model.ReportBill
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.home.R
import app.damail.android.feature.home.common.DayPart
import app.damail.android.feature.home.common.PageMargin
import app.damail.android.feature.home.common.PullRefresh
import app.damail.android.feature.home.common.Section
import app.damail.android.feature.home.common.SummaryText
import app.damail.android.feature.home.common.Tile
import app.damail.android.feature.home.common.TileGrid
import app.damail.android.feature.home.common.dateLine
import app.damail.android.feature.home.common.dayPartOf
import app.damail.android.feature.home.common.mediumDay
import app.damail.android.feature.home.common.rememberListPadding
import app.damail.android.feature.home.common.rememberNumberFormat
import app.damail.android.feature.home.common.rememberOpen
import kotlinx.coroutines.flow.map
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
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
    val date = remember(today) { dateLine(today) }
    // The greeting alone is the large title (greeting plus a long user name wrapped onto two lines); who and when go below it.
    // Date only: usernames are often full addresses, and the miuix subtitle wraps instead of ellipsizing.
    val subtitle = date
    PageScaffold(title = greeting, subtitle = subtitle, onBack = null, bottomInset = bottomInset) { padding ->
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
    val all = stringResource(R.string.home_all)
    val listState = rememberLazyListState()
    ScrollToTopOnTabReselect(listState)
    LazyColumn(state = listState, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.error != null) {
            item(key = "error", contentType = "error") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = PageMargin + 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(state.error.userMessage(), Modifier.weight(1f), fontSize = 13.sp, color = MiuixTheme.colorScheme.error)
                    Text(
                        stringResource(UiR.string.common_retry),
                        Modifier.clickable(onClick = onRetry).padding(horizontal = 8.dp, vertical = 14.dp),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (broken.isNotEmpty()) {
            item(key = "sync-error", contentType = "banner") {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 4.dp),
                    insideMargin = PaddingValues(16.dp),
                    colors = CardDefaults.defaultColors(MiuixTheme.colorScheme.errorContainer, MiuixTheme.colorScheme.onErrorContainer),
                    pressFeedbackType = PressFeedbackType.Sink,
                    showIndication = true,
                    onClick = { onOpen(Route.Mailboxes) },
                ) {
                    Text(stringResource(R.string.home_sync_error, broken.joinToString(", ")), fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.home_fix), fontSize = 13.sp)
                }
            }
        }
        if (report?.summary != null) {
            item(key = "summary", contentType = "section") {
                Section(
                    title = stringResource(R.string.home_today_summary, Dates.short(report.createdAt)),
                    action = stringResource(R.string.home_view_daily),
                    onAction = { onOpen(Route.Report(report.id)) },
                ) { SummaryText(report.summary.orEmpty(), Modifier.padding(16.dp), maxLines = 8) }
            }
        }
        item(key = "tiles", contentType = "tiles") { TileGrid(tiles, Modifier.padding(vertical = 8.dp)) }
        // Without a loaded overview the lists would read as "nothing to do", which is not known yet.
        if (overview != null) {
            item(key = "needs-reply", contentType = "section") {
                Section(
                    title = needsReplyTitle,
                    action = all,
                    onAction = { onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = NEEDS_REPLY_QUERY, title = needsReplyTitle))) },
                ) { ThreadRows(overview.needsReply, stringResource(R.string.home_needs_reply_empty), onOpen) }
            }
            item(key = "important", contentType = "section") {
                Section(
                    title = importantTitle,
                    action = all,
                    onAction = { onOpen(Route.Mailbox(MailFilter(MailView.Important, query = "is:unread", title = importantTitle))) },
                ) { ThreadRows(overview.important, stringResource(R.string.home_important_empty), onOpen) }
            }
        }
        if (bills.isNotEmpty()) {
            item(key = "bills", contentType = "section") {
                Section(title = stringResource(R.string.home_bills)) { BillRows(bills, today, onOpen) }
            }
        }
        item(key = "entries", contentType = "entries") { QuickEntries(state, onOpen) }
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
    val followUpsTitle = stringResource(R.string.home_tile_follow_ups)
    val riskyTitle = stringResource(R.string.home_tile_risky)
    val pendingTitle = stringResource(R.string.home_tile_pending)
    fun count(value: Int?) = value?.let(numbers::format) ?: "–"
    val titles = listOf(inboxTitle, todayTitle, importantTitle, needsReplyTitle, followUpsTitle, riskyTitle, pendingTitle)
    return remember(stats, overview, onOpen, titles) {
        buildList {
            val pending = overview?.pendingApprovals ?: 0
            if (pending > 0) {
                add(Tile("pending", pendingTitle, count(pending), highlight = true, onClick = { onOpen(Route.Outbox) }))
            }
            add(
                Tile("inbox", inboxTitle, count(stats?.inboxUnreadTotal), onClick = {
                    onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = "is:unread", title = inboxTitle)))
                }),
            )
            add(
                Tile("today", todayTitle, count(stats?.receivedToday), onClick = {
                    onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = "after:today", title = todayTitle)))
                }),
            )
            add(
                Tile("important", importantTitle, count(stats?.importantUnread), onClick = {
                    onOpen(Route.Mailbox(MailFilter(MailView.Important, query = "is:unread", title = importantTitle)))
                }),
            )
            val needs = overview?.let { count(it.needsReplyCount) + if (it.needsReplyMore) "+" else "" }
            add(
                Tile("needs-reply", needsReplyTitle, needs ?: "–", onClick = {
                    onOpen(Route.Mailbox(MailFilter(MailView.Inbox, query = NEEDS_REPLY_QUERY, title = needsReplyTitle)))
                }),
            )
            val followUps = stats?.followUpsDue ?: 0
            if (followUps > 0) {
                add(Tile("follow-ups", followUpsTitle, count(followUps), onClick = { onOpen(Route.Mailbox(MailFilter(MailView.Waiting))) }))
            }
            val risky = stats?.riskyUnread ?: 0
            if (risky > 0) {
                add(Tile("risky", riskyTitle, count(risky), onClick = { onOpen(Route.Mailbox(MailFilter(MailView.Risky))) }))
            }
        }
    }
}

@Composable
private fun ThreadRows(threads: List<ThreadSummary>, empty: String, onOpen: (Route) -> Unit) {
    if (threads.isEmpty()) {
        Text(empty, Modifier.padding(16.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        return
    }
    val noSubject = stringResource(R.string.home_no_subject)
    Column {
        threads.forEach { thread ->
            val sender = thread.from.name?.takeIf { it.isNotBlank() } ?: thread.from.address.orEmpty()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(Route.Thread(thread.threadId)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SenderAvatar(thread.from.name, thread.from.address, size = 36.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            sender,
                            Modifier.weight(1f),
                            fontWeight = if (thread.unread) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            Dates.short(thread.lastDate),
                            Modifier.padding(start = 8.dp),
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Text(
                        thread.subject.ifBlank { noSubject },
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun BillRows(bills: List<ReportBill>, today: LocalDate, onOpen: (Route) -> Unit) {
    val noSubject = stringResource(R.string.home_no_subject)
    Column {
        bills.forEach { bill ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(Route.Thread(bill.threadId)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(bill.subject.ifBlank { noSubject }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        bill.from,
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    bill.amount?.let { Text(it, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                    bill.dueDate?.let { due ->
                        Text(
                            stringResource(R.string.home_due_on, mediumDay(due)),
                            fontSize = 12.sp,
                            color =
                            if (isSoon(due, today)) {
                                MiuixTheme.colorScheme.error
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickEntries(state: OverviewUiState, onOpen: (Route) -> Unit) {
    val numbers = rememberNumberFormat()
    val drafts = state.stats?.draftsTotal ?: 0
    Card(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp)) {
        EntryRow(stringResource(R.string.home_entry_stats), { Icon(DamailIcons.Chart, null) }) { onOpen(Route.Analytics) }
        EntryRow(stringResource(R.string.home_entry_reports), { Icon(DamailIcons.Report, null) }) { onOpen(Route.Reports) }
        EntryRow(stringResource(R.string.home_entry_subscriptions), { Icon(DamailIcons.Unsubscribe, null) }) { onOpen(Route.Subscriptions) }
        EntryRow(stringResource(R.string.home_entry_contacts), { Icon(DamailIcons.Group, null) }) { onOpen(Route.Contacts) }
        EntryRow(
            stringResource(R.string.home_entry_outbox),
            { Icon(DamailIcons.Outbox, null) },
            summary = drafts.takeIf { it > 0 }?.let(numbers::format),
        ) { onOpen(Route.Outbox) }
    }
}

@Composable
private fun EntryRow(title: String, icon: @Composable () -> Unit, summary: String? = null, onClick: () -> Unit) {
    ArrowPreference(
        title = title,
        summary = summary,
        startAction = { Column(Modifier.padding(end = 4.dp)) { icon() } },
        onClick = onClick,
    )
}

private fun isPast(due: String?, today: LocalDate): Boolean {
    val day = due?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return false
    return day.isBefore(today)
}

private fun isSoon(due: String, today: LocalDate): Boolean {
    val day = runCatching { LocalDate.parse(due.take(10)) }.getOrNull() ?: return false
    return day.isBefore(today.plusDays(3))
}

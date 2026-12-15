package app.damail.android.feature.people.subscriptions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.MailView
import app.damail.android.core.model.SubscriptionFilter
import app.damail.android.core.model.SubscriptionMethod
import app.damail.android.core.model.SubscriptionRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.people.R
import app.damail.android.feature.people.common.InlineEmpty
import app.damail.android.feature.people.common.InlineError
import app.damail.android.feature.people.common.InlineLoading
import app.damail.android.feature.people.common.PageMargin
import app.damail.android.feature.people.common.PullRefresh
import app.damail.android.feature.people.common.WithSnackbar
import app.damail.android.feature.people.common.rememberListPadding
import app.damail.android.feature.people.common.rememberOpen
import app.damail.android.feature.people.common.rememberSnackbarState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.URI
import app.damail.android.core.ui.R as UiR

@Composable
internal fun SubscriptionsScreen() {
    val vm = graphViewModel { SubscriptionsViewModel(it.subscriptionsRepository()) }
    val state by vm.state.collectAsStateWithLifecycle()
    SubscriptionsContent(
        state = state,
        events = vm.events,
        onFilter = vm::selectFilter,
        onSort = vm::selectSort,
        onLoadMore = vm::loadMore,
        onRefresh = vm::refreshNow,
        onRetry = vm::retry,
        onAskUnsubscribe = vm::askUnsubscribe,
        onConfirm = vm::confirmUnsubscribe,
        onDismissConfirm = vm::dismissConfirm,
        onOpen = rememberOpen(),
    )
}

@Composable
internal fun SubscriptionsContent(
    state: SubscriptionsUiState,
    events: Flow<SubscriptionsEvent>,
    onFilter: (SubscriptionFilter) -> Unit,
    onSort: (SubscriptionSort) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: suspend () -> Unit,
    onRetry: () -> Unit,
    onAskUnsubscribe: (SubscriptionRow) -> Unit,
    onConfirm: () -> Unit,
    onDismissConfirm: () -> Unit,
    onOpen: (Route) -> Unit,
) {
    val context = LocalContext.current
    val snackbars = rememberSnackbarState()
    val outbox = stringResource(R.string.people_outbox)
    var latest by remember { mutableStateOf<SubscriptionsEvent?>(null) }
    LaunchedEffect(events) { events.collect { latest = it } }
    val event = latest
    val failureText = (event as? SubscriptionsEvent.Failed)?.error?.userMessage()
    LaunchedEffect(event) {
        when (event) {
            is SubscriptionsEvent.Done -> snackbars.showSnackbar(event.message)

            is SubscriptionsEvent.Unconfirmed -> snackbars.showSnackbar(event.message)

            // The page of a web-only unsubscribe opens in a Custom Tab; the user finishes there.
            is SubscriptionsEvent.OpenPage -> context.openUrl(event.url)

            // The unsubscribe mail waits in the outbox for its undo window; offer the way there.
            is SubscriptionsEvent.MailQueued ->
                if (snackbars.showSnackbar(event.message, actionLabel = outbox) == SnackbarResult.ActionPerformed) onOpen(Route.Outbox)

            is SubscriptionsEvent.Failed -> snackbars.showSnackbar(failureText.orEmpty())

            null -> Unit
        }
    }
    // A failed refresh behind data that is already on screen is a one-line banner, not a full-screen error.
    val failure = state.error?.takeIf { state.items != null }

    PageScaffold(
        title = stringResource(R.string.people_subscriptions_title),
        onBack = rememberPop(),
        actions = { SortMenu(state.sort, onSort, Modifier.padding(end = 12.dp)) },
    ) { padding ->
        WithSnackbar(snackbars, padding) {
            PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
                val listState = rememberLazyListState()
                LaunchedEffect(listState, state.hasMore) {
                    if (state.hasMore) {
                        snapshotFlow {
                            listState.layoutInfo.let { info ->
                                (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                                    info.totalItemsCount - 6
                            }
                        }
                            .distinctUntilChanged()
                            .filter { it }
                            .collect { onLoadMore() }
                    }
                }
                val methodLabels = methodLabels()
                LazyColumn(state = listState, contentPadding = rememberListPadding(padding)) {
                    item(key = "filters", contentType = "filters") { Filters(state, onFilter) }
                    val items = state.items
                    when {
                        state.loading -> item(key = "loading", contentType = "loading") { InlineLoading() }

                        items == null -> item(key = "error", contentType = "error") {
                            InlineError(state.error?.userMessage().orEmpty(), onRetry)
                        }

                        else -> {
                            if (failure != null) {
                                item(key = "refresh-error", contentType = "error-line") { ErrorLine(failure.userMessage(), onRetry) }
                            }
                            if (items.isEmpty()) {
                                item(key = "empty", contentType = "empty") {
                                    InlineEmpty(
                                        stringResource(
                                            if (state.filter ==
                                                SubscriptionFilter.All
                                            ) {
                                                R.string.people_subs_empty_all
                                            } else {
                                                R.string.people_subs_empty
                                            },
                                        ),
                                    )
                                }
                            } else {
                                items(items, key = { it.key }, contentType = { "subscription" }) { row ->
                                    SubscriptionItem(
                                        row = row,
                                        working = row.key in state.working,
                                        methodLabels = methodLabels,
                                        onUnsubscribe = { onAskUnsubscribe(row) },
                                        onOpenMail = { address ->
                                            onOpen(Route.Search(MailFilter(view = MailView.All, query = "from:$address")))
                                        },
                                    )
                                }
                                if (state.loadingMore) item(key = "more", contentType = "more") { InlineLoading(height = 64.dp) }
                            }
                        }
                    }
                }
            }
        }
    }

    ConfirmDialog(row = state.confirming, labels = methodLabels(), onDismiss = onDismissConfirm, onConfirm = onConfirm)
}

/** The web page's three sortable columns, each ascending or descending; one popup, a pick closes it. */
@Composable
private fun SortMenu(sort: SubscriptionSort, onSort: (SubscriptionSort) -> Unit, modifier: Modifier = Modifier) {
    val fields =
        listOf(
            SubscriptionSortField.Count to stringResource(R.string.people_subs_sort_count),
            SubscriptionSortField.OpenRate to stringResource(R.string.people_subs_sort_open_rate),
            SubscriptionSortField.LastDate to stringResource(R.string.people_subs_sort_last_date),
        )
    val descending = stringResource(R.string.people_subs_sort_desc)
    val ascending = stringResource(R.string.people_subs_sort_asc)
    val entries =
        remember(sort, onSort, fields, descending, ascending) {
            listOf(
                DropdownEntry(
                    fields.map { (field, label) ->
                        DropdownItem(label, selected = sort.field == field, onClick = { onSort(sort.copy(field = field)) })
                    },
                ),
                DropdownEntry(
                    listOf(
                        DropdownItem(descending, selected = sort.descending, onClick = { onSort(sort.copy(descending = true)) }),
                        DropdownItem(ascending, selected = !sort.descending, onClick = { onSort(sort.copy(descending = false)) }),
                    ),
                ),
            )
        }
    OverlayIconDropdownMenu(entries = entries, modifier = modifier, collapseOnSelection = true) {
        Icon(DamailIcons.Sort, contentDescription = stringResource(R.string.people_subs_sort))
    }
}

@Composable
private fun Filters(state: SubscriptionsUiState, onFilter: (SubscriptionFilter) -> Unit) {
    val tabs =
        listOf(
            stringResource(R.string.people_filter_all, state.counts.all),
            stringResource(R.string.people_filter_rarely, state.counts.ignored),
            stringResource(R.string.people_filter_unsubscribed, state.counts.unsubscribed),
        )
    TabRowWithContour(
        tabs = tabs,
        selectedTabIndex = SubscriptionFilter.entries.indexOf(state.filter),
        onTabSelected = { onFilter(SubscriptionFilter.entries[it]) },
        modifier = Modifier.padding(horizontal = PageMargin, vertical = 8.dp),
    )
}

@Composable
private fun ErrorLine(message: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin + 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), fontSize = 13.sp, color = MiuixTheme.colorScheme.error)
        Text(
            stringResource(UiR.string.common_retry),
            Modifier.clickable(onClick = onRetry).padding(horizontal = 8.dp, vertical = 14.dp),
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

/** Labels of the ways to unsubscribe, resolved once for the whole list. */
private class MethodLabels(val oneClick: String, val mailto: String, val link: String, val bodyLink: String) {
    fun of(row: SubscriptionRow): String = when {
        row.method == SubscriptionMethod.OneClick -> oneClick
        row.method == SubscriptionMethod.Mailto -> mailto
        row.fromBody -> bodyLink
        else -> link
    }
}

@Composable
private fun methodLabels(): MethodLabels = MethodLabels(
    oneClick = stringResource(R.string.people_method_one_click),
    mailto = stringResource(R.string.people_method_mailto),
    link = stringResource(R.string.people_method_link),
    bodyLink = stringResource(R.string.people_method_body_link),
)

@Composable
private fun SubscriptionItem(
    row: SubscriptionRow,
    working: Boolean,
    methodLabels: MethodLabels,
    onUnsubscribe: () -> Unit,
    onOpenMail: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = row.address != null) { row.address?.let(onOpenMail) }
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SenderAvatar(row.name, row.address, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    row.name.ifBlank {
                        row.address.orEmpty()
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.address.orEmpty(),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val rate = if (row.count > 0) (row.count - row.unread) * 100 / row.count else 0
                Text(
                    stringResource(R.string.people_sub_detail, methodLabels.of(row), row.count, rate, Dates.short(row.lastDate)),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val done = row.unsubscribed?.takeIf { it.counts }
            if (done != null) {
                Text(
                    stringResource(
                        when (done.status) {
                            "unconfirmed" -> R.string.people_status_requested
                            "opened" -> R.string.people_status_opened
                            else -> R.string.people_status_done
                        },
                    ),
                    Modifier.padding(horizontal = 8.dp),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                IconButton(onClick = onUnsubscribe, enabled = !working) {
                    Icon(DamailIcons.Unsubscribe, contentDescription = stringResource(R.string.people_unsubscribe))
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(row: SubscriptionRow?, labels: MethodLabels, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    // Keep the last row while the dialog animates out.
    val shown = remember { arrayOfNulls<SubscriptionRow>(1) }
    if (row != null) shown[0] = row
    val current = row ?: shown[0]
    val isLink = current?.method == SubscriptionMethod.Link
    OverlayDialog(
        show = row != null,
        title = stringResource(R.string.people_confirm_title, current?.let { it.name.ifBlank { it.address.orEmpty() } }.orEmpty()),
        // Show where a web unsubscribe goes before opening it.
        summary = if (isLink) {
            current.url?.let(::hostOf)?.let {
                stringResource(R.string.people_will_open, it)
            }
        } else {
            current?.let(labels::of)
        },
        onDismissRequest = onDismiss,
    ) {
        Row {
            TextButton(stringResource(UiR.string.common_cancel), onDismiss, Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                stringResource(if (isLink) R.string.people_open_page else R.string.people_unsubscribe),
                onConfirm,
                Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

internal fun hostOf(url: String): String? = runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() }

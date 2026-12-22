package app.damail.android.feature.people.subscriptions

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.MailView
import app.damail.android.core.model.SubscriptionFilter
import app.damail.android.core.model.SubscriptionMethod
import app.damail.android.core.model.SubscriptionRow
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.PullRefresh
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.groupColor
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.people.R
import app.damail.android.feature.people.common.ErrorLine
import app.damail.android.feature.people.common.GlassMenuButton
import app.damail.android.feature.people.common.GlassMenuCapsule
import app.damail.android.feature.people.common.InlineEmpty
import app.damail.android.feature.people.common.InlineError
import app.damail.android.feature.people.common.InlineLoading
import app.damail.android.feature.people.common.LoadMoreAtEnd
import app.damail.android.feature.people.common.WithSnackbar
import app.damail.android.feature.people.common.rememberListPadding
import app.damail.android.feature.people.common.rememberOpen
import app.damail.android.feature.people.common.rememberSnackbarState
import kotlinx.coroutines.flow.Flow
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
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
        subtitle = stringResource(R.string.people_subs_window),
        onBack = rememberPop(),
        style = PageStyle.Plain,
        bottomToolbar = {
            FilterButton(state, onFilter)
            Spacer(Modifier.weight(1f))
            SortButton(state.sort, onSort)
        },
    ) { padding ->
        WithSnackbar(snackbars, padding) {
            PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
                val listState = rememberLazyListState()
                LoadMoreAtEnd(listState, state.hasMore, onLoadMore)
                LazyColumn(state = listState, contentPadding = rememberListPadding(padding)) {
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
                                    val all = state.filter == SubscriptionFilter.All
                                    InlineEmpty(stringResource(if (all) R.string.people_subs_empty_all else R.string.people_subs_empty))
                                }
                            } else {
                                itemsIndexed(items, key = { _, it -> it.key }, contentType = { _, _ -> "subscription" }) { index, row ->
                                    SubscriptionItem(
                                        row = row,
                                        working = row.key in state.working,
                                        divider = index < items.lastIndex,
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
private fun SortButton(sort: SubscriptionSort, onSort: (SubscriptionSort) -> Unit) {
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
    GlassMenuButton(DamailIcons.Sort, stringResource(R.string.people_sort), entries)
}

/** The current filter with its count; the menu shows all three. Blue while the list is narrowed. */
@Composable
private fun FilterButton(state: SubscriptionsUiState, onFilter: (SubscriptionFilter) -> Unit) {
    val labels =
        listOf(
            stringResource(R.string.people_filter_all, state.counts.all),
            stringResource(R.string.people_filter_rarely, state.counts.ignored),
            stringResource(R.string.people_filter_unsubscribed, state.counts.unsubscribed),
        )
    val items =
        remember(state.filter, onFilter, labels) {
            SubscriptionFilter.entries.mapIndexed { index, filter ->
                DropdownItem(labels[index], selected = state.filter == filter, onClick = { onFilter(filter) })
            }
        }
    GlassMenuCapsule(
        icon = DamailIcons.Filter,
        text = labels[SubscriptionFilter.entries.indexOf(state.filter)],
        contentDescription = stringResource(R.string.people_filter),
        items = items,
        active = state.filter != SubscriptionFilter.All,
    )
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

private val RowAvatar = 40.dp
private val RowGap = 12.dp

@Composable
private fun SubscriptionItem(
    row: SubscriptionRow,
    working: Boolean,
    divider: Boolean,
    onUnsubscribe: () -> Unit,
    onOpenMail: (String) -> Unit,
) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = row.address != null, role = Role.Button) { row.address?.let(onOpenMail) }
            .rowDivider(divider, start = PageMargin + RowAvatar + RowGap, end = PageMargin)
            .padding(horizontal = PageMargin, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SenderAvatar(row.name, row.address, size = RowAvatar)
        Column(Modifier.weight(1f).padding(start = RowGap)) {
            Text(
                row.name.ifBlank { row.address.orEmpty() },
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(row.address.orEmpty(), fontSize = 14.sp, lineHeight = 19.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.people_sub_detail, row.count, row.count, openRate(row), Dates.short(row.lastDate)),
                fontSize = 14.sp,
                lineHeight = 19.sp,
                color = muted,
                maxLines = 1,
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
                Modifier.padding(start = 12.dp),
                fontSize = 14.sp,
                color = muted,
                maxLines = 1,
            )
        } else {
            UnsubscribeButton(enabled = !working, onUnsubscribe)
        }
    }
}

/** Share of the list's mail that was read, in percent. */
internal fun openRate(row: SubscriptionRow): Int = if (row.count > 0) (row.count - row.unread) * 100 / row.count else 0

/** A small red capsule; the area that takes the tap is 48 dp high, so a near miss does not open the search. */
@Composable
private fun UnsubscribeButton(enabled: Boolean, onClick: () -> Unit) {
    val red = MiuixTheme.colorScheme.error
    val presses = remember { MutableInteractionSource() }
    Box(
        Modifier
            .clickable(presses, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(start = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.people_unsubscribe),
            Modifier
                .alpha(if (enabled) 1f else 0.4f)
                .clip(CircleShape)
                .background(red.copy(alpha = 0.13f))
                .indication(presses, LocalIndication.current)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = red,
            maxLines = 1,
        )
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
        backgroundColor = groupColor(),
        title = stringResource(R.string.people_confirm_title, current?.let { it.name.ifBlank { it.address.orEmpty() } }.orEmpty()),
        // How it is done, and for a web unsubscribe where it goes, before opening it.
        summary =
        listOfNotNull(
            current?.let(labels::of),
            current?.url?.takeIf { isLink }?.let(::hostOf)?.let { stringResource(R.string.people_will_open, it) },
        ).joinToString(" · "),
        onDismissRequest = onDismiss,
    ) {
        Row {
            TextButton(stringResource(UiR.string.common_cancel), onDismiss, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            TextButton(
                stringResource(if (isLink) R.string.people_open_page else R.string.people_unsubscribe),
                onConfirm,
                Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(color = MiuixTheme.colorScheme.error),
            )
        }
    }
}

internal fun hostOf(url: String): String? = runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() }

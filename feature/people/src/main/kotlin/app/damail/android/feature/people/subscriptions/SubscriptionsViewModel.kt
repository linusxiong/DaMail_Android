package app.damail.android.feature.people.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.SubscriptionCounts
import app.damail.android.core.model.SubscriptionFilter
import app.damail.android.core.model.SubscriptionMethod
import app.damail.android.core.model.SubscriptionRow
import app.damail.android.core.model.SubscriptionUnsubscribeStatus
import app.damail.android.feature.people.common.keepWhileLoading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the list is ordered by, as the server's `sort` parameter knows it. */
enum class SubscriptionSortField(val wire: String) { Count("count"), OpenRate("openRate"), LastDate("lastDate") }

/** The web page's choices: the three columns, each ascending or descending. The server's own default is count, descending. */
data class SubscriptionSort(val field: SubscriptionSortField = SubscriptionSortField.Count, val descending: Boolean = true) {
    val isDefault: Boolean get() = this == Default

    companion object {
        val Default = SubscriptionSort()
    }
}

data class SubscriptionsUiState(
    val filter: SubscriptionFilter = SubscriptionFilter.All,
    val sort: SubscriptionSort = SubscriptionSort.Default,
    /** Null until the cache or the network answered. */
    val items: List<SubscriptionRow>? = null,
    val total: Int = 0,
    /** Which list [items] are; behind [filter] and [sort] for a moment while the next one loads. */
    val shown: Pair<SubscriptionFilter, SubscriptionSort> = filter to sort,
    /** Size of each filter, for the tab labels (known once any page has arrived). */
    val counts: SubscriptionCounts = SubscriptionCounts(),
    val refreshing: Boolean = true,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    /** The row the user is about to unsubscribe from (confirmation dialog). */
    val confirming: SubscriptionRow? = null,
    /** Rows whose unsubscribe request is in flight (keys, see [SubscriptionRow.key]). */
    val working: Set<String> = emptySet(),
) {
    val loading: Boolean get() = items == null && error == null
    val hasMore: Boolean get() = items != null && items.size < total
}

/** What happened to an unsubscribe request; shown once. */
sealed interface SubscriptionsEvent {
    /** Unsubscribed (the sender accepted a one-click request). [message] is the server's localized text. */
    data class Done(val message: String) : SubscriptionsEvent

    /** The sender did not answer in time; it may still have worked. */
    data class Unconfirmed(val message: String) : SubscriptionsEvent

    /** Only a web page is offered: open [url] and finish there. */
    data class OpenPage(val url: String) : SubscriptionsEvent

    /** An unsubscribe mail was queued in the outbox, where it can still be undone. */
    data class MailQueued(val message: String, val draftId: Long?) : SubscriptionsEvent

    data class Failed(val error: Throwable) : SubscriptionsEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionsViewModel(
    private val repository: SubscriptionsRepository,
    private val pageSize: Int = SubscriptionsRepository.PAGE_SIZE,
) : ViewModel() {
    private data class Core(
        val filter: SubscriptionFilter = SubscriptionFilter.All,
        val sort: SubscriptionSort = SubscriptionSort.Default,
        /** The first page of [filter] has arrived; before that the cache stands in. */
        val loaded: Boolean = false,
        val items: List<SubscriptionRow> = emptyList(),
        val total: Int = 0,
        /** Sizes of all filters, kept while switching filters. */
        val counts: SubscriptionCounts? = null,
        /** Pages of [filter] fetched so far (the server numbers pages from 1). */
        val pages: Int = 0,
        val refreshing: Boolean = true,
        val loadingMore: Boolean = false,
        val error: Throwable? = null,
        val confirming: SubscriptionRow? = null,
        val working: Set<String> = emptySet(),
    )

    private val core = MutableStateFlow(Core())
    private val eventChannel = Channel<SubscriptionsEvent>(Channel.BUFFERED)
    private var loadJob: Job? = null

    val events: Flow<SubscriptionsEvent> = eventChannel.receiveAsFlow()

    val state: StateFlow<SubscriptionsUiState> =
        combine(core, core.map { it.filter }.distinctUntilChanged().flatMapLatest(::cachedPage)) { c, (filter, cached) ->
            // The cache only holds the default order; another order waits for its own first page. Right after a switch the
            // page here is still the one of the filter before.
            val stand = cached?.takeIf { c.sort.isDefault && c.filter == filter }
            SubscriptionsUiState(
                filter = c.filter,
                sort = c.sort,
                items = if (c.loaded) c.items else stand?.items,
                total = if (c.loaded) c.total else stand?.total ?: 0,
                counts = c.counts ?: cached?.counts ?: SubscriptionCounts(),
                refreshing = c.refreshing,
                loadingMore = c.loadingMore,
                error = c.error,
                confirming = c.confirming,
                working = c.working,
            )
        }.keepWhileLoading(
            isLoading = { it.loading },
            keep = { state, before -> state.copy(items = before.items, total = before.total, shown = before.shown) },
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SubscriptionsUiState())

    init {
        startLoad(SubscriptionFilter.All)
    }

    private fun cachedPage(filter: SubscriptionFilter) = repository.observeFirstPage(filter).map { filter to it }

    fun selectFilter(filter: SubscriptionFilter) {
        if (filter != core.value.filter) startLoad(filter)
    }

    fun selectSort(sort: SubscriptionSort) {
        if (sort != core.value.sort) startLoad(core.value.filter, sort)
    }

    fun retry() = startLoad(core.value.filter)

    /** Pull to refresh: the list stays on screen until the new first page arrives. */
    suspend fun refreshNow() {
        val filter = core.value.filter
        core.update { it.copy(refreshing = true, error = null) }
        fetchFirstPage(filter, core.value.sort)
    }

    fun loadMore() {
        val current = core.value
        if (!current.loaded || current.loadingMore || current.refreshing || current.items.size >= current.total) return
        core.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val page = repository.load(current.filter, current.pages + 1, pageSize, current.sort)
                core.update { s ->
                    if (s.filter != current.filter || s.sort != current.sort) {
                        s
                    } else {
                        s.copy(
                            items = (s.items + page.items).distinctBy { it.key },
                            total = page.total,
                            counts = page.counts,
                            pages = s.pages + 1,
                            loadingMore = false,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                core.update { it.copy(loadingMore = false) }
                eventChannel.trySend(SubscriptionsEvent.Failed(e))
            }
        }
    }

    /** The user tapped "unsubscribe": ask for confirmation first. */
    fun askUnsubscribe(row: SubscriptionRow) {
        if (row.isUnsubscribed || row.key in core.value.working) return
        core.update { it.copy(confirming = row) }
    }

    fun dismissConfirm() {
        core.update { it.copy(confirming = null) }
    }

    /**
     * Unsubscribes from the row being confirmed. By the sender's method this is a one-click request, an
     * unsubscribe mail queued in the outbox, or a web page to open (opened right away, then recorded).
     */
    fun confirmUnsubscribe() {
        val row = core.value.confirming ?: return
        core.update { it.copy(confirming = null, working = it.working + row.key) }
        viewModelScope.launch {
            try {
                if (row.method == SubscriptionMethod.Link &&
                    row.url != null
                ) {
                    eventChannel.trySend(SubscriptionsEvent.OpenPage(row.url.orEmpty()))
                }
                val result = repository.unsubscribe(row.latestMessageId)
                when {
                    result.status == SubscriptionUnsubscribeStatus.Opened ->
                        // The page was already opened from the row; use the server's address only when the row had none.
                        if (row.url == null && result.url != null) eventChannel.trySend(SubscriptionsEvent.OpenPage(result.url.orEmpty()))

                    result.status == SubscriptionUnsubscribeStatus.Unconfirmed -> eventChannel.trySend(
                        SubscriptionsEvent.Unconfirmed(result.message),
                    )

                    result.method == SubscriptionMethod.Mailto -> eventChannel.trySend(
                        SubscriptionsEvent.MailQueued(result.message, result.draftId),
                    )

                    else -> eventChannel.trySend(SubscriptionsEvent.Done(result.message))
                }
                // Rows move between filters (an unsubscribed list is no longer "rarely opened"), so reload the first page.
                fetchFirstPage(core.value.filter, core.value.sort)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                eventChannel.trySend(SubscriptionsEvent.Failed(e))
            } finally {
                core.update { it.copy(working = it.working - row.key) }
            }
        }
    }

    private fun startLoad(filter: SubscriptionFilter, sort: SubscriptionSort = core.value.sort) {
        loadJob?.cancel()
        core.update {
            it.copy(
                filter = filter,
                sort = sort,
                loaded = false,
                items = emptyList(),
                total = 0,
                pages = 0,
                refreshing = true,
                loadingMore = false,
                error = null,
            )
        }
        loadJob = viewModelScope.launch { fetchFirstPage(filter, sort) }
    }

    private suspend fun fetchFirstPage(filter: SubscriptionFilter, sort: SubscriptionSort) {
        try {
            val page = repository.load(filter, 1, pageSize, sort)
            core.update { s ->
                if (s.filter != filter || s.sort != sort) {
                    s
                } else {
                    s.copy(
                        loaded = true,
                        items = page.items,
                        total = page.total,
                        counts = page.counts,
                        pages = 1,
                        refreshing = false,
                        error = null,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            core.update { s -> if (s.filter != filter || s.sort != sort) s else s.copy(refreshing = false, error = e) }
        }
    }
}

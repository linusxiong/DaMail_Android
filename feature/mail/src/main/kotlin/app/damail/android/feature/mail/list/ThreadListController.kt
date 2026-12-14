package app.damail.android.feature.mail.list

import app.damail.android.core.model.ThreadPage
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.PAGE_SIZE
import app.damail.android.feature.mail.data.ThreadQuery
import app.damail.android.feature.mail.data.toQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ListPhase {
    /** Nothing to show yet (no cache, request in flight). */
    Loading,
    Ready,

    /** The first request failed and there is nothing cached. */
    Failed,
}

/** One thread list: rows, paging, refresh and multi-select. Only ever replaced by new instances on real change. */
data class ThreadListState(
    val filter: MailFilter,
    val unreadOnly: Boolean = false,
    val items: List<ThreadSummary> = emptyList(),
    val nextCursor: String? = null,
    val phase: ListPhase = ListPhase.Loading,
    /** A pull-to-refresh is running (drives the indicator). */
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    /** The last "load more" failed; no automatic retry until the user taps retry. */
    val loadMoreFailed: Boolean = false,
    val error: Throwable? = null,
    val selected: Set<String> = emptySet(),
) {
    val selecting: Boolean get() = selected.isNotEmpty()
}

/** One-shot messages for the UI (toasts). */
sealed interface ListEvent {
    data class Failed(val error: Throwable) : ListEvent

    data object SyncStarted : ListEvent

    data class MarkedRead(val count: Int) : ListEvent
}

/**
 * State machine behind a thread list (mailbox pages and search results share it). Cache-first first
 * page, cursor pagination, merge-on-refresh so deeper pages survive a live update, and optimistic
 * batch actions that roll back on failure. Runs on [scope] (a ViewModel's scope); all state changes
 * happen on that scope's thread.
 */
class ThreadListController(
    private val source: ThreadSource,
    private val scope: CoroutineScope,
    initialFilter: MailFilter,
    initialUnreadOnly: Boolean = false,
    private val reconcileDelayMillis: Long = RECONCILE_DELAY_MILLIS,
    autoLoad: Boolean = true,
) {
    private val _state = MutableStateFlow(ThreadListState(initialFilter, initialUnreadOnly))
    val state: StateFlow<ThreadListState> = _state.asStateFlow()

    private val _events = Channel<ListEvent>(Channel.BUFFERED)
    val events: Flow<ListEvent> = _events.receiveAsFlow()

    /** Bumped when the list is replaced as a whole; late answers for an older one are dropped. */
    private var generation = 0

    /** Bumped on every change of the rows; a rollback only restores a snapshot nothing else touched. */
    private var version = 0
    private var loadJob: Job? = null
    private var refreshJob: Job? = null
    private var moreJob: Job? = null
    private var reconcileJob: Job? = null
    private var refreshQueued = false

    init {
        if (autoLoad) load()
    }

    private fun query(): ThreadQuery = _state.value.let { it.filter.toQuery(it.unreadOnly) }

    private fun change(block: (ThreadListState) -> ThreadListState) {
        version++
        _state.update(block)
    }

    // ---- loading ----

    /** Shows another list. No-op when it is the one already shown. */
    fun setFilter(filter: MailFilter, unreadOnly: Boolean = false) {
        val cur = _state.value
        if (cur.filter == filter && cur.unreadOnly == unreadOnly) return
        listOf(loadJob, refreshJob, moreJob, reconcileJob).forEach { it?.cancel() }
        generation++
        version++
        _state.value = ThreadListState(filter, unreadOnly)
        load()
    }

    fun setUnreadOnly(on: Boolean) = setFilter(_state.value.filter, on)

    private fun load() {
        val gen = generation
        val q = query()
        loadJob =
            scope.launch {
                val cached = runCatchingNonCancel { source.cachedPage(q) }
                if (gen != generation) return@launch
                if (cached != null) {
                    change {
                        it.copy(
                            items = cached.items.distinctBy { t ->
                                t.threadId
                            },
                            nextCursor = cached.nextCursor,
                            phase = ListPhase.Ready,
                        )
                    }
                }
                fetchFirst(gen, q)?.let { e ->
                    // Cached rows stay on screen when offline; only an empty screen shows the error.
                    if (gen == generation && _state.value.phase != ListPhase.Ready) change { it.copy(phase = ListPhase.Failed, error = e) }
                }
            }
    }

    /** Fetches and merges the first page. Returns the failure, or null on success (or when superseded). */
    private suspend fun fetchFirst(gen: Int, q: ThreadQuery): Throwable? = try {
        val page = source.page(q, null)
        if (gen == generation) change { mergeFirstPage(it, page) }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e
    }

    /** Pull-to-refresh ([userInitiated]) or a silent refresh after a live event. */
    fun refresh(userInitiated: Boolean = true) {
        if (userInitiated) _state.update { it.copy(refreshing = true) }
        if (refreshJob?.isActive == true) {
            // The running request may predate whatever triggered this one; go again when it is done.
            refreshQueued = true
            return
        }
        val gen = generation
        val q = query()
        refreshJob =
            scope.launch {
                val failure = fetchFirst(gen, q)
                if (gen != generation) return@launch
                if (refreshQueued) {
                    refreshQueued = false
                    refreshJob = null
                    refresh(userInitiated = false)
                    return@launch
                }
                _state.update { it.copy(refreshing = false) }
                if (failure != null && userInitiated) {
                    if (_state.value.phase == ListPhase.Ready) {
                        _events.trySend(ListEvent.Failed(failure))
                    } else {
                        change { it.copy(phase = ListPhase.Failed, error = failure) }
                    }
                }
            }
    }

    /** Retry from the error screen. */
    fun retry() {
        val cur = _state.value
        if (cur.phase != ListPhase.Failed) return
        loadJob?.cancel()
        _state.update { it.copy(phase = ListPhase.Loading, error = null) }
        generation++
        load()
    }

    fun loadMore() {
        val cur = _state.value
        val cursor = cur.nextCursor ?: return
        if (cur.phase != ListPhase.Ready || cur.loadingMore || cur.loadMoreFailed) return
        val gen = generation
        val q = query()
        _state.update { it.copy(loadingMore = true) }
        moreJob =
            scope.launch {
                try {
                    val page = source.page(q, cursor)
                    if (gen != generation) return@launch
                    change { s -> if (s.nextCursor == cursor) appendPage(s, page) else s.copy(loadingMore = false) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (gen == generation) _state.update { it.copy(loadingMore = false, loadMoreFailed = true) }
                }
            }
    }

    fun retryLoadMore() {
        _state.update { it.copy(loadMoreFailed = false) }
        loadMore()
    }

    // ---- selection ----

    fun toggleSelect(threadId: String) = _state.update { s ->
        s.copy(
            selected = if (threadId in
                s.selected
            ) {
                s.selected - threadId
            } else {
                s.selected + threadId
            },
        )
    }

    fun selectAll() = _state.update { s ->
        if (s.selected.size ==
            s.items.size
        ) {
            s
        } else {
            s.copy(selected = s.items.mapTo(HashSet()) { it.threadId })
        }
    }

    fun clearSelection() = _state.update { s -> if (s.selected.isEmpty()) s else s.copy(selected = emptySet()) }

    // ---- actions ----

    /** Applies [action] to [ids] (default: the selection) right away and rolls back if the server refuses. */
    fun act(action: RowAction, ids: Set<String>? = null) {
        val before = _state.value
        val targetIds = ids ?: before.selected
        val targets = before.items.filter { it.threadId in targetIds }
        if (targets.isEmpty()) return
        val snapshotItems = before.items
        val snapshotCursor = before.nextCursor
        change { it.copy(items = applyOptimistic(it.items, targetIds, action), selected = emptySet()) }
        val mine = version
        val gen = generation
        val q = query()
        // Merged copies (same mail in several mailboxes) are handled together with their representative.
        val threadIds = targets.flatMap { listOf(it.threadId) + it.copyThreadIds }.distinct()
        scope.launch {
            val failure =
                try {
                    if (action == RowAction.Junk) source.junk(threadIds) else source.batch(threadIds, requireNotNull(action.threadAction))
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e
                }
            if (gen != generation) return@launch
            if (failure != null) {
                // Only restore the snapshot when nothing else changed the rows meanwhile; otherwise resync.
                if (version ==
                    mine
                ) {
                    change { it.copy(items = snapshotItems, nextCursor = snapshotCursor) }
                } else {
                    refresh(userInitiated = false)
                }
                _events.trySend(ListEvent.Failed(failure))
                return@launch
            }
            persistFirstPage(q)
            source.refreshNav()
            if (action.changesMembership) scheduleReconcile()
        }
    }

    /** Marks everything unread in the current scope as read (not just the loaded rows). */
    fun markAllRead() {
        val gen = generation
        val q = query()
        scope.launch {
            try {
                val count = source.markRead(q)
                if (gen != generation) return@launch
                change { s -> s.copy(items = s.items.map { if (it.unread) it.copy(unread = false) else it }) }
                _events.trySend(ListEvent.MarkedRead(count))
                persistFirstPage(q)
                source.refreshNav()
                scheduleReconcile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.trySend(ListEvent.Failed(e))
            }
        }
    }

    /** Reports a non-list failure (sync, …) through the same toast channel. */
    fun report(event: ListEvent) {
        _events.trySend(event)
    }

    private suspend fun persistFirstPage(q: ThreadQuery) {
        val s = _state.value
        // A cached first page needs the cursor that follows it; once more pages are loaded we do not have it.
        if (s.phase != ListPhase.Ready || s.items.size > PAGE_SIZE) return
        runCatchingNonCancel { source.cachePage(q, ThreadPage(s.items, s.nextCursor)) }
    }

    /** Reloads the first page shortly after local changes so rows that should have left (or joined) the list do. */
    private fun scheduleReconcile() {
        reconcileJob?.cancel()
        reconcileJob =
            scope.launch {
                delay(reconcileDelayMillis)
                refresh(userInitiated = false)
            }
    }

    private companion object {
        const val RECONCILE_DELAY_MILLIS = 800L
    }
}

private inline fun <T> runCatchingNonCancel(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/** Rows are ordered newest first by (lastDate, latestMessageId), as on the server. */
private fun ThreadSummary.sortsBefore(other: ThreadSummary): Boolean {
    val byDate = lastDate.compareTo(other.lastDate)
    return if (byDate != 0) byDate < 0 else latestMessageId < other.latestMessageId
}

/**
 * Installs a freshly fetched first page. Pages loaded further down stay (rows older than the fresh
 * page's last row), duplicates go, rows equal to what was there keep their instance so unchanged
 * rows do not recompose, and the selection loses rows that are gone.
 */
internal fun mergeFirstPage(cur: ThreadListState, page: ThreadPage): ThreadListState {
    val old = cur.items
    val oldById = HashMap<String, ThreadSummary>(old.size * 2)
    old.forEach { oldById[it.threadId] = it }
    val fresh = page.items.distinctBy { it.threadId }.map { f -> oldById[f.threadId]?.takeIf { it == f } ?: f }
    val last = fresh.lastOrNull()
    val tail =
        if (page.nextCursor == null || last == null) {
            emptyList()
        } else {
            val freshIds = fresh.mapTo(HashSet()) { it.threadId }
            old.filter { it.threadId !in freshIds && it.sortsBefore(last) }
        }
    val items = if (tail.isEmpty()) fresh else fresh + tail
    // Kept deeper pages continue where they ended (null: the list had been loaded completely).
    val cursor = if (tail.isEmpty()) page.nextCursor else cur.nextCursor
    val selected =
        if (cur.selected.isEmpty()) {
            cur.selected
        } else {
            val ids = items.mapTo(HashSet()) { it.threadId }
            cur.selected.filterTo(HashSet()) { it in ids }.let { kept -> if (kept.size == cur.selected.size) cur.selected else kept }
        }
    return cur.copy(
        items = if (items == old) old else items,
        nextCursor = cursor,
        phase = ListPhase.Ready,
        error = null,
        loadMoreFailed = false,
        selected = selected,
    )
}

internal fun appendPage(cur: ThreadListState, page: ThreadPage): ThreadListState {
    val ids = cur.items.mapTo(HashSet()) { it.threadId }
    val added = page.items.distinctBy { it.threadId }.filter { it.threadId !in ids }
    return cur.copy(items = cur.items + added, nextCursor = page.nextCursor, loadingMore = false)
}

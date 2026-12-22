package app.damail.android.feature.mail.list

import app.damail.android.core.model.ThreadPage
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.PAGE_SIZE
import app.damail.android.feature.mail.data.SortedPage
import app.damail.android.feature.mail.data.ThreadQuery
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

/** One-shot messages for the UI (toasts). */
sealed interface ListEvent {
    data class Failed(val error: Throwable) : ListEvent

    data object SyncStarted : ListEvent

    data class MarkedRead(val count: Int) : ListEvent
}

/** Rows a tab that drops part of every page collects before it waits for the user: about a screen and a half. */
internal const val FILL_ROWS = 12

/** Pages in a row without anything for the tab after which it stops reading by itself. */
internal const val MAX_EMPTY_PAGES = 5

/**
 * State machine behind a thread list (mailbox pages and search results share it). Cache-first first
 * page, cursor pagination, merge-on-refresh so deeper pages survive a live update, and optimistic
 * batch actions that roll back on failure. An inbox can be split into tabs ([setTab]); the lists of the
 * tabs that are not shown are kept, so coming back is instant. Runs on [scope] (a ViewModel's scope); all
 * state changes happen on that scope's thread.
 */
class ThreadListController(
    private val source: ThreadSource,
    private val scope: CoroutineScope,
    initialFilter: MailFilter,
    initialUnreadOnly: Boolean = false,
    initialTab: InboxTab = InboxTab.All,
    private val reconcileDelayMillis: Long = RECONCILE_DELAY_MILLIS,
    autoLoad: Boolean = true,
) {
    private val _state = MutableStateFlow(ThreadListState(initialFilter, initialUnreadOnly, initialTab))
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

    /** The same mailbox's other tabs (and unread-only variants) as they were left. */
    private val parked = HashMap<Pair<InboxTab, Boolean>, ThreadListState>()

    /**
     * Conversations an action has taken out of the lists, with the number of the last request for a page that may have been
     * answered before it. In a list of several searches a conversation can come up again further down, where it is older.
     */
    private val leaving = HashMap<String, Int>()
    private var requests = 0

    init {
        if (autoLoad) load()
    }

    private fun query(): ThreadQuery = _state.value.query

    private fun change(block: (ThreadListState) -> ThreadListState) {
        version++
        _state.update(block)
    }

    // ---- loading ----

    /** The first load of a controller made with `autoLoad = false`, on [tab]. */
    fun start(tab: InboxTab) {
        if (loadJob != null) return
        _state.update { it.copy(tab = tab) }
        load()
    }

    /** Shows another list. No-op when it is the one already shown. */
    fun setFilter(filter: MailFilter, unreadOnly: Boolean = false) = show(filter, unreadOnly, InboxTab.All)

    fun setUnreadOnly(on: Boolean) = _state.value.let { show(it.filter, on, it.tab) }

    fun setTab(tab: InboxTab) = _state.value.let { show(it.filter, it.unreadOnly, tab) }

    /** The user changed the tabs: [selected] of the new [tabs] is shown, what was read for tabs that are not among them is dropped. */
    fun setTabs(tabs: List<InboxTab>, selected: InboxTab) {
        setTab(selected)
        parked.keys.retainAll { (tab, _) -> tab in tabs }
    }

    private fun show(filter: MailFilter, unreadOnly: Boolean, tab: InboxTab) {
        val cur = _state.value
        if (cur.filter == filter && cur.unreadOnly == unreadOnly && cur.tab == tab) return
        listOf(loadJob, refreshJob, moreJob, reconcileJob).forEach { it?.cancel() }
        refreshQueued = false
        generation++
        version++
        if (filter != cur.filter) {
            parked.clear()
        } else if (cur.phase == ListPhase.Ready) {
            parked[cur.tab to cur.unreadOnly] =
                cur.copy(refreshing = false, loadingMore = false, loadMoreFailed = false, selected = emptySet(), selectMode = false)
        }
        _state.value = parked.remove(tab to unreadOnly)
            ?: fromRead(cur, tab, unreadOnly).takeIf { filter == cur.filter }
            ?: ThreadListState(filter, unreadOnly, tab)
        load()
    }

    /**
     * What a list that has been read already says about one that has not. Rows only: where the list goes on is for the server
     * to say, and so is what the rows cannot tell ([ThreadQuery.accepts]).
     */
    private fun fromRead(cur: ThreadListState, tab: InboxTab, unreadOnly: Boolean): ThreadListState? {
        val rules = tab.rules
        val rows =
            when {
                // The same tab under other rules: what still belongs to it.
                cur.tab.id == tab.id && cur.unreadOnly == unreadOnly ->
                    cur.items.filter { rules == null || rules.accepts(it) }

                // "Primary" is the whole inbox minus some rows.
                rules != null && tab.searches == null && InboxTab.All to unreadOnly in parked ->
                    parked.getValue(InboxTab.All to unreadOnly).items.filter(rules::accepts)

                // The unread rows among those read so far.
                unreadOnly -> parked[tab to false]?.items.orEmpty().filter { it.unread }

                else -> emptyList()
            }
        if (rows.isEmpty()) return null
        return ThreadListState(cur.filter, unreadOnly, tab, items = rows, phase = ListPhase.Ready)
    }

    private fun load() {
        val gen = generation
        val q = query()
        loadJob =
            scope.launch {
                if (_state.value.phase != ListPhase.Ready) {
                    val cached = runCatchingNonCancel { source.cachedPage(q) }
                    if (gen != generation) return@launch
                    if (cached == null) {
                        _state.update { it.copy(lookedUp = true) }
                    } else {
                        change {
                            it.copy(
                                items = cached.items.distinctBy { t -> t.threadId },
                                nextCursor = cached.nextCursor,
                                phase = ListPhase.Ready,
                            )
                        }
                    }
                }
                val failure = fetchFirst(gen, q)
                if (gen != generation) return@launch
                if (failure == null) {
                    fill(q)
                } else {
                    // Cached rows stay on screen when offline; only an empty screen shows the error.
                    change {
                        if (it.phase ==
                            ListPhase.Ready
                        ) {
                            it.copy(settled = true)
                        } else {
                            it.copy(phase = ListPhase.Failed, error = failure)
                        }
                    }
                }
            }
    }

    private suspend fun readPage(q: ThreadQuery, cursor: String?): SortedPage {
        val number = ++requests
        val page = source.page(q, cursor)
        return page.without(leaving.filterValues { number <= it }.keys)
    }

    /** Fetches and merges the first page. Returns the failure, or null on success (or when superseded). */
    private suspend fun fetchFirst(gen: Int, q: ThreadQuery): Throwable? = try {
        val page = readPage(q, null)
        if (gen == generation) change { mergePage(it, page, first = true) }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e
    }

    /** A page may keep only a few rows for this tab: read on until there is a screen of them, then cache that. */
    private suspend fun fill(q: ThreadQuery) {
        if (q.rules == null) return
        val s = _state.value
        if (s.items.size < FILL_ROWS && s.loadsMoreByItself) loadMore() else persistFirstPage(q)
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
                if (failure == null) {
                    fill(q)
                } else if (userInitiated) {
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

    /**
     * Reads the next page. A list that drops rows ([ThreadQuery.rules]) reads on until it has found a screen of them,
     * but at most [MAX_EMPTY_PAGES] pages in a row with none: a mailbox full of promotions must not be read to its end
     * for a tab that shows none of them. It then waits ([ThreadListState.paused]) for the next call.
     */
    fun loadMore() {
        val cur = _state.value
        if (cur.nextCursor == null || cur.phase != ListPhase.Ready || cur.loadingMore || cur.loadMoreFailed) return
        val gen = generation
        val q = query()
        _state.update { it.copy(loadingMore = true, paused = false) }
        moreJob =
            scope.launch {
                var found = 0
                var empty = 0
                try {
                    while (true) {
                        val cursor = _state.value.nextCursor ?: break
                        val page = readPage(q, cursor)
                        if (gen != generation) return@launch
                        // A refresh moved the place to continue meanwhile: this page is not the next one any more.
                        if (_state.value.nextCursor != cursor) {
                            if (q.rules == null) break else continue
                        }
                        change { mergePage(it, page, first = false) }
                        if (q.rules == null) break
                        val kept = page.rows.size
                        found += kept
                        empty = if (kept == 0) empty + 1 else 0
                        if (found >= FILL_ROWS || empty >= MAX_EMPTY_PAGES) break
                    }
                    val paused = empty >= MAX_EMPTY_PAGES && _state.value.nextCursor != null
                    _state.update { it.copy(loadingMore = false, paused = paused) }
                    if (q.rules != null) persistFirstPage(q)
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

    /** Enters multi-select with nothing selected. */
    fun startSelecting() = _state.update { it.copy(selectMode = true) }

    fun toggleSelect(threadId: String) = _state.update { s ->
        s.copy(selectMode = true, selected = if (threadId in s.selected) s.selected - threadId else s.selected + threadId)
    }

    fun selectAll() = _state.update { s ->
        if (s.selected.size == s.items.size) s else s.copy(selected = s.items.mapTo(HashSet()) { it.threadId })
    }

    /** Unselects everything but stays in multi-select. */
    fun selectNone() = _state.update { it.copy(selectMode = true, selected = emptySet()) }

    /** Leaves multi-select. */
    fun clearSelection() = _state.update { s -> if (s.selecting) s.copy(selected = emptySet(), selectMode = false) else s }

    // ---- actions ----

    /**
     * Applies [action] to [ids] (default: the selection) right away and rolls back if the server refuses. [asked]: the
     * rows among them that the user has just confirmed ([RowChanges]).
     */
    fun act(action: RowAction, ids: Set<String>? = null, asked: List<ThreadSummary> = emptyList()) = apply(
        ids = ids ?: _state.value.selected,
        asked = asked,
        changesMembership = action.changesMembership,
        effect = { items, targets -> applyOptimistic(items, targets, action) },
        request = { if (action == RowAction.Junk) source.junk(it) else source.batch(it, requireNotNull(action.threadAction)) },
    )

    /** Moves the threads [ids] to a folder of their mailbox; [within] as in [ThreadSource.move], [asked] as in [act]. */
    fun move(ids: Set<String>, folderId: Long, within: String? = null, asked: List<ThreadSummary> = emptyList()) = apply(
        ids = ids,
        asked = asked,
        changesMembership = true,
        effect = { items, targets -> items.filterNot { it.threadId in targets } },
        request = { source.move(it, folderId, within) },
    )

    private fun apply(
        ids: Set<String>,
        asked: List<ThreadSummary>,
        changesMembership: Boolean,
        effect: (List<ThreadSummary>, Set<String>) -> List<ThreadSummary>,
        request: suspend (List<String>) -> Unit,
    ) {
        val before = _state.value
        val here = before.items.filter { it.threadId in ids }
        // A live event may have taken a row out of this list while the user was being asked: read elsewhere, put into
        // another category. The answer was about the mail, so it counts all the same.
        val targets = here + asked.filter { a -> here.none { it.threadId == a.threadId } }
        if (targets.isEmpty()) return
        val lists = parked + (before.key to before)
        change { it.copy(items = effect(it.items, ids), selected = emptySet(), selectMode = false) }
        // The other tabs hold the same threads.
        parked.entries.forEach { it.setValue(it.value.copy(items = effect(it.value.items, ids))) }
        val mine = version
        val gen = generation
        val q = query()
        // Merged copies (same mail in several mailboxes) are handled together with their representative.
        val threadIds = targets.flatMap { listOf(it.threadId) + it.copyThreadIds }.distinct()
        val leaves = effect(targets, ids).isEmpty()
        if (leaves) threadIds.forEach { leaving[it] = Int.MAX_VALUE }
        scope.launch {
            val failure =
                try {
                    request(threadIds)
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e
                }
            if (leaves) threadIds.forEach { if (failure == null) leaving[it] = requests else leaving.remove(it) }
            if (failure != null) {
                parked.clear()
                // Only restore the snapshot when nothing else changed the rows meanwhile; otherwise resync.
                if (version == mine) {
                    change { it.copy(items = before.items, nextCursor = before.nextCursor, readTo = before.readTo) }
                } else {
                    // A refresh reads the top of the list only: further down the rows are put back from what they were.
                    lists[_state.value.key]?.takeIf { it.filter == _state.value.filter }?.let { list ->
                        val rows = list.items.filter { it.threadId in ids }
                        change { it.copy(items = undo(it.items, rows, effect(rows, ids))) }
                    }
                    refresh(userInitiated = false)
                }
                _events.trySend(ListEvent.Failed(failure))
                return@launch
            }
            if (gen == generation) persistFirstPage(q)
            source.refreshNav()
            if (changesMembership) scheduleReconcile()
        }
    }

    /** Marks everything unread in the current scope as read (not just the loaded rows). */
    fun markAllRead() {
        val gen = generation
        val q = query()
        scope.launch {
            try {
                val count = source.markRead(q)
                _events.trySend(ListEvent.MarkedRead(count))
                parked.clear()
                if (gen == generation) {
                    change { s -> s.copy(items = s.items.map { if (it.unread) it.copy(unread = false) else it }) }
                    persistFirstPage(q)
                }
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
        if (s.phase != ListPhase.Ready) return
        val page =
            when {
                s.items.size <= PAGE_SIZE -> ThreadPage(s.items, s.nextCursor)

                // A cached page needs the cursor that follows it, and once more pages are loaded we do not have it. The
                // repository has cached the page itself.
                q.rules == null -> return

                // Nobody else caches a stripped list: better the top of it with no way on than a few rows of one page.
                else -> ThreadPage(s.items.take(PAGE_SIZE), null)
            }
        runCatchingNonCancel { source.cachePage(q, page) }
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

package app.damail.android.feature.mail.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.MailRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Everything a mailbox page draws. [nav] keeps its identity until a counter or name really changes. */
data class MailListUiState(
    val list: ThreadListState,
    val nav: MailNav,
    val context: ListContext,
    /**
     * A manual sync request is on its way (until the server has accepted it, not until the mailbox is done). The
     * servers's per-mailbox status is deliberately not part of this: it can read "syncing" for as long as a big
     * mailbox takes, or stay stale after missed events, and a spinner tied to it spun for minutes on a phone.
     * That status lives on the mailboxes page.
     */
    val syncing: Boolean = false,
)

/** Mail tab and pushed mailbox pages: one thread list plus the shared navigation data. */
class MailListViewModel(
    private val repo: MailRepository,
    liveEvents: Flow<LiveEvent>,
    initialFilter: MailFilter,
    private val liveDebounceMillis: Long = LIVE_DEBOUNCE_MILLIS,
) : ViewModel() {
    private val controller = ThreadListController(repo, viewModelScope, initialFilter)
    private val syncRequested = MutableStateFlow(false)

    val state: StateFlow<MailListUiState> =
        combine(controller.state, repo.nav, syncRequested) { list, nav, requested -> buildState(list, nav, requested) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                buildState(controller.state.value, repo.nav.value, false),
            )

    val events: Flow<ListEvent> = controller.events

    private var liveFlush: Job? = null
    private var listDirty = false

    init {
        viewModelScope.launch {
            repo.loadCachedNav()
            repo.refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS)
        }
        viewModelScope.launch { liveEvents.collect(::onLive) }
    }

    private fun buildState(list: ThreadListState, nav: MailNav, requested: Boolean): MailListUiState =
        MailListUiState(list, nav, listContext(list.filter, nav), syncing = requested)

    // ---- live events: refresh the visible list and the counters, bursts coalesced ----

    private fun onLive(event: LiveEvent) {
        val list = controller.state.value
        val nav = repo.nav.value
        val scopeAccount = list.filter.accountId ?: list.filter.folderId?.let { nav.folderById[it]?.accountId }
        val eventAccount =
            when (event) {
                is LiveEvent.NewMessages -> event.accountId
                is LiveEvent.MessagesUpdated -> event.accountId
                is LiveEvent.AccountStatusChanged -> event.accountId
                is LiveEvent.FollowUpsUpdated -> event.accountId
                else -> return
            }
        if (scopeAccount == null || scopeAccount == eventAccount) listDirty = true
        liveFlush?.cancel()
        liveFlush =
            viewModelScope.launch {
                delay(liveDebounceMillis)
                if (listDirty) controller.refresh(userInitiated = false)
                listDirty = false
                repo.refreshNav()
            }
    }

    /** The screen came back (tab switch, app resumed): counters and mailbox names may have changed meanwhile. */
    fun onResume() {
        viewModelScope.launch { repo.refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS) }
    }

    // ---- list ----

    fun setFilter(filter: MailFilter) = controller.setFilter(filter, unreadOnly = false)

    fun setUnreadOnly(on: Boolean) = controller.setUnreadOnly(on)

    fun refresh() {
        controller.refresh(userInitiated = true)
        viewModelScope.launch { repo.refreshNav() }
    }

    fun retry() = controller.retry()

    fun loadMore() = controller.loadMore()

    fun retryLoadMore() = controller.retryLoadMore()

    fun toggleSelect(threadId: String) = controller.toggleSelect(threadId)

    fun selectAll() = controller.selectAll()

    fun clearSelection() = controller.clearSelection()

    fun act(action: RowAction, ids: Set<String>? = null) = controller.act(action, ids)

    fun markAllRead() = controller.markAllRead()

    /** Asks the server to sync the mailbox (or all mailboxes) behind this list; results arrive as live events. */
    fun sync() {
        val current = buildState(controller.state.value, repo.nav.value, syncRequested.value)
        if (current.syncing || !current.context.canSync) return
        syncRequested.value = true
        viewModelScope.launch {
            try {
                repo.sync(current.context.syncAccountId)
                controller.report(ListEvent.SyncStarted)
                repo.refreshNav()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                controller.report(ListEvent.Failed(e))
            } finally {
                syncRequested.value = false
            }
        }
    }

    private companion object {
        const val LIVE_DEBOUNCE_MILLIS = 700L
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val NAV_MIN_AGE_MILLIS = 10_000L
    }
}

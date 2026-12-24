package app.damail.android.feature.mail.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.DamailException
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    /** The tabs over an inbox; null when the list has none or the user prefers one plain list. */
    val tabs: InboxTabs? = null,
    /** The list could have tabs, so the menu offers both ways to look at it. */
    val canHaveTabs: Boolean = false,
)

/**
 * A mailbox page: one thread list plus the shared navigation data. [inboxTabs] are the stored tabs between "Primary" and
 * "All Mail", null when the user prefers one plain list; [saveCategories] changes that choice.
 */
class MailListViewModel(
    private val repo: MailRepository,
    liveEvents: Flow<LiveEvent>,
    initialFilter: MailFilter,
    private val inboxTabs: Flow<List<InboxTabSpec>?> = flowOf(DefaultInboxTabs),
    private val saveCategories: suspend (Boolean) -> Unit = {},
    private val liveDebounceMillis: Long = LIVE_DEBOUNCE_MILLIS,
) : ViewModel() {
    private val filter = initialFilter

    /** Until the stored choice has been read: tabs, the default. Going back and forth would make the page jump. */
    private val assumed = hasInboxTabs(filter, repo.nav.value)
    private val controller =
        ThreadListController(
            repo,
            viewModelScope,
            initialFilter,
            initialTab = if (assumed) InboxTab(TAB_PRIMARY) else InboxTab.All,
            autoLoad = false,
        )
    private val syncRequested = MutableStateFlow(false)

    /** The tabs over the list; null while it has none. */
    private var tabs: List<InboxTab>? = null

    /** The same for the row of tabs. Which one is selected is up to the list. */
    private val tabRow = MutableStateFlow(InboxTabs(specs = null, selected = TAB_PRIMARY).takeIf { assumed })

    val state: StateFlow<MailListUiState> =
        combine(controller.state, repo.nav, syncRequested, tabRow, ::buildState)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                buildState(controller.state.value, repo.nav.value, false, tabRow.value),
            )

    val events: Flow<ListEvent> = controller.events

    /** Everything that is done to rows goes through here; some of it is asked first. */
    val changes = RowChanges(controller) { repo.nav.value }

    private var liveFlush: Job? = null
    private var listDirty = false

    /** The tabs with unread mail, and what the answer was given for. */
    private var knownUnread: Pair<Any, Set<String>>? = null

    init {
        viewModelScope.launch {
            // Which tabs there are depends on the stored choice and on the counters, both on the device after the first run.
            val specs = inboxTabs.first()
            repo.loadCachedNav()
            showTabs(specs.takeIf { hasInboxTabs(filter, repo.nav.value) }, repo.nav.value)
            controller.start(tabs?.first() ?: InboxTab.All)
            launch { followTabs() }
            repo.refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS)
        }
        viewModelScope.launch { liveEvents.collect(::onLive) }
    }

    private fun buildState(list: ThreadListState, nav: MailNav, requested: Boolean, tabs: InboxTabs?): MailListUiState = MailListUiState(
        list = list,
        nav = nav,
        context = listContext(list.filter, nav),
        syncing = requested,
        tabs = tabs?.copy(selected = list.tab.id, unread = tabs.unread - list.tab.id),
        canHaveTabs = hasInboxTabs(list.filter, nav),
    )

    // ---- inbox tabs ----

    /** Shows or hides the tabs as the settings and the counters say, and keeps their unread dots current. */
    private suspend fun followTabs() {
        combine(repo.nav, inboxTabs, ::Pair).collectLatest { (nav, stored) ->
            val had = tabs
            val specs = stored.takeIf { hasInboxTabs(filter, nav) }
            showTabs(specs, nav)
            val now = tabs
            if (now != had) {
                if (now == null) {
                    controller.setTab(InboxTab.All)
                } else {
                    // The tab that is shown stays, also under other rules. When it is gone, or there were none: "Primary".
                    val shown = controller.state.value.tab.id.takeIf { had != null }
                    controller.setTabs(now, now.firstOrNull { it.id == shown } ?: now.first())
                }
            }
            if (now != null) {
                val unread = unreadTabs(now, nav)
                tabRow.update { it?.copy(unread = unread) }
            }
        }
    }

    private fun showTabs(specs: List<InboxTabSpec>?, nav: MailNav) {
        tabs = specs?.let { inboxTabs(it, nav.labels) }
        tabRow.update { row -> specs?.let { InboxTabs(it, TAB_PRIMARY, row?.unread.orEmpty()) } }
    }

    /** Asked once per change of the counters. An answer that did not come leaves the dots as they are. */
    private suspend fun unreadTabs(tabs: List<InboxTab>, nav: MailNav): Set<String> {
        val total = unreadCount(filter, nav)
        if (total == 0) return emptySet()
        val at = listOf(tabs, total, nav.stats?.categories?.mapValues { it.value.unread }, nav.stats?.labels?.mapValues { it.value.unread })
        knownUnread?.let { (then, unread) -> if (then == at) return unread }
        return try {
            repo.tabsWithUnread(filter, tabs).also { knownUnread = at to it }
        } catch (_: DamailException) {
            tabRow.value?.unread.orEmpty()
        }
    }

    /** Shows the tab with this [id]. */
    fun setTab(id: String) {
        tabs?.firstOrNull { it.id == id }?.let(controller::setTab)
    }

    /** Tabs or one plain list, for every inbox and remembered. */
    fun showCategories(on: Boolean) {
        viewModelScope.launch { saveCategories(on) }
    }

    // ---- live events: refresh the visible list and the counters, bursts coalesced ----

    private fun onLive(event: LiveEvent) {
        val nav = repo.nav.value
        val scopeAccount = filter.accountId ?: filter.folderId?.let { nav.folderById[it]?.accountId }
        val eventAccount =
            when (event) {
                is LiveEvent.NewMessages -> event.accountId
                is LiveEvent.MessagesUpdated -> event.accountId
                is LiveEvent.AccountStatusChanged -> event.accountId
                is LiveEvent.FollowUpsUpdated -> event.accountId
                else -> return
            }
        if (scopeAccount == null || eventAccount == LiveEvent.ANY_ACCOUNT || scopeAccount == eventAccount) listDirty = true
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

    fun setUnreadOnly(on: Boolean) = controller.setUnreadOnly(on)

    fun refresh() {
        controller.refresh(userInitiated = true)
        viewModelScope.launch { repo.refreshNav() }
    }

    fun retry() = controller.retry()

    fun loadMore() = controller.loadMore()

    fun retryLoadMore() = controller.retryLoadMore()

    fun startSelecting() = controller.startSelecting()

    fun toggleSelect(threadId: String) = controller.toggleSelect(threadId)

    fun selectAll() = controller.selectAll()

    fun selectNone() = controller.selectNone()

    fun clearSelection() = controller.clearSelection()

    fun act(action: RowAction, ids: Set<String>? = null) = changes.act(action, ids)

    /** Moves threads ([ids], default: the selection) to a folder of their mailbox. */
    fun move(folderId: Long, ids: Set<String>? = null) = changes.move(folderId, ids)

    fun markAllRead() = controller.markAllRead()

    /** Asks the server to sync the mailbox (or all mailboxes) behind this list; results arrive as live events. */
    fun sync() {
        val context = listContext(filter, repo.nav.value)
        if (syncRequested.value || !context.canSync) return
        syncRequested.value = true
        viewModelScope.launch {
            try {
                repo.sync(context.syncAccountId)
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

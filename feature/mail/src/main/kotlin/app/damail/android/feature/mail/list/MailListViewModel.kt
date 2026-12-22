package app.damail.android.feature.mail.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.DamailException
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.MailRepository
import app.damail.android.feature.mail.data.toQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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
    /** The tabs over an inbox; null when the list has none or the user prefers one plain list. */
    val tabs: InboxTabs? = null,
    /** The list could have tabs, so the menu offers both ways to look at it. */
    val canHaveTabs: Boolean = false,
)

/**
 * A mailbox page: one thread list plus the shared navigation data. [categories] is the stored choice between tabs and
 * one plain list, [saveCategories] changes it.
 */
class MailListViewModel(
    private val repo: MailRepository,
    liveEvents: Flow<LiveEvent>,
    initialFilter: MailFilter,
    private val categories: Flow<Boolean> = flowOf(true),
    private val saveCategories: suspend (Boolean) -> Unit = {},
    private val liveDebounceMillis: Long = LIVE_DEBOUNCE_MILLIS,
) : ViewModel() {
    private val filter = initialFilter

    /** Until the stored choice has been read: tabs, the default. Going back and forth would make the page jump. */
    private val assumed = splits(repo.nav.value, enabled = true)
    private val controller = ThreadListController(repo, viewModelScope, initialFilter, initialTab = tabFor(assumed), autoLoad = false)
    private val syncRequested = MutableStateFlow(false)

    /** Tabs with unread mail; null while the list has no tabs. */
    private val tabUnread = MutableStateFlow(emptySet<InboxTab>().takeIf { assumed })

    val state: StateFlow<MailListUiState> =
        combine(controller.state, repo.nav, syncRequested, tabUnread, ::buildState)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                buildState(controller.state.value, repo.nav.value, false, tabUnread.value),
            )

    val events: Flow<ListEvent> = controller.events

    private var liveFlush: Job? = null
    private var listDirty = false

    /** The unread answers of the tabs, each with the counters it was given for. */
    private val knownUnread = HashMap<InboxTab, Pair<List<Int?>, Boolean>>()

    init {
        viewModelScope.launch {
            // Which tab opens depends on the stored choice and on the counters, both on the device after the first run.
            repo.loadCachedNav()
            val split = splits(repo.nav.value, categories.first())
            controller.start(tabFor(split))
            launch { followTabs(split) }
            repo.refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS)
        }
        viewModelScope.launch { liveEvents.collect(::onLive) }
    }

    private fun buildState(list: ThreadListState, nav: MailNav, requested: Boolean, unread: Set<InboxTab>?): MailListUiState =
        MailListUiState(
            list = list,
            nav = nav,
            context = listContext(list.filter, nav),
            syncing = requested,
            tabs = unread?.let { InboxTabs(list.tab, it - list.tab) },
            canHaveTabs = hasInboxTabs(list.filter, nav),
        )

    // ---- inbox tabs ----

    private fun splits(nav: MailNav, enabled: Boolean) = enabled && hasInboxTabs(filter, nav)

    private fun tabFor(split: Boolean) = if (split) InboxTab.Primary else InboxTab.All

    /** Shows or hides the tabs as the setting and the counters say, and keeps their unread dots current. */
    private suspend fun followTabs(splitAtStart: Boolean) {
        val split = combine(repo.nav, categories, ::splits).distinctUntilChanged()
        val selected = controller.state.map { it.tab }.distinctUntilChanged()
        var before = splitAtStart
        combine(split, repo.nav, selected, ::Triple).collectLatest { (on, nav, tab) ->
            if (before != on) controller.setTab(tabFor(on))
            before = on
            if (!on) {
                tabUnread.value = null
            } else {
                if (tabUnread.value == null) tabUnread.value = emptySet()
                val unread = InboxTab.entries.filterTo(HashSet()) { it != InboxTab.All && it != tab && hasUnread(it, nav) }
                tabUnread.value = unread
            }
        }
    }

    /**
     * Whether [tab] holds unread mail. The counters cover all folders, so they can only rule it out; otherwise the inbox
     * is asked, once per change of the counters.
     */
    private suspend fun hasUnread(tab: InboxTab, nav: MailNav): Boolean {
        val stats = nav.stats?.categories.orEmpty()
        val counters = (tab.categories.ifEmpty { tab.without }).sorted().map { stats[it]?.unread } + unreadCount(filter, nav)
        if (counters.last() == 0 || (tab.without.isEmpty() && counters.dropLast(1).all { (it ?: 0) == 0 })) return false
        knownUnread[tab]?.let { (at, answer) -> if (at == counters) return answer }
        return try {
            repo.hasUnread(filter.toQuery(tab = tab)).also { knownUnread[tab] = counters to it }
        } catch (_: DamailException) {
            false
        }
    }

    fun setTab(tab: InboxTab) = controller.setTab(tab)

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

    fun act(action: RowAction, ids: Set<String>? = null) = controller.act(action, ids)

    /** Moves threads ([ids], default: the selection) to a folder of their mailbox. */
    fun move(folderId: Long, ids: Set<String>? = null) {
        val context = listContext(filter, repo.nav.value)
        val within = if (context.inTrash) {
            MailNav.TRASH
        } else if (context.inJunk) {
            MailNav.JUNK
        } else {
            null
        }
        controller.move(ids ?: controller.state.value.selected, folderId, within)
    }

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

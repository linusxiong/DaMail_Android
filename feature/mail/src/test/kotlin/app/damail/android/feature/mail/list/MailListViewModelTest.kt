package app.damail.android.feature.mail.list

import app.cash.turbine.test
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.CountPair
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.model.MailBatchResult
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MailView
import app.damail.android.core.model.MarkReadRequest
import app.damail.android.core.model.MarkReadResult
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.SemanticSearchRequest
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.model.SyncResponse
import app.damail.android.core.model.ThreadBatchRequest
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.MailActionsApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.data.MailRepository
import app.damail.android.feature.mail.threads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeMailApi : MailApi {
    var accountStatus = AccountStatus.Idle
    var accountsCalls = 0
    var statsCalls = 0
    val threadCalls = mutableListOf<Triple<String?, Long?, Long?>>()
    val queries = mutableListOf<String?>()
    var categories = emptyMap<String, CountPair>()

    /** Asked with limit = 1 or `is:unread`: does this tab hold unread mail? */
    var unreadIn: (String) -> Boolean = { false }
    val probes = mutableListOf<String>()
    var page = ThreadPage(threads(3), null)

    override suspend fun accounts(): List<AccountSummary> {
        accountsCalls++
        return listOf(
            AccountSummary(1, "Work", "work@example.com", status = accountStatus, inboxUnread = 2),
            AccountSummary(2, "Home", "home@example.com", status = AccountStatus.Idle),
        )
    }

    override suspend fun folders(): List<Folder> = emptyList()

    override suspend fun labels(): List<Label> = emptyList()

    override suspend fun stats(): MailStats {
        statsCalls++
        return MailStats(unreadTotal = 2, categories = categories)
    }

    override suspend fun threads(
        view: String?,
        accountId: Long?,
        folderId: Long?,
        query: String?,
        cursor: String?,
        limit: Int?,
    ): ThreadPage {
        if (query.orEmpty().endsWith("is:unread")) {
            probes += query.orEmpty()
            return ThreadPage(if (unreadIn(query.orEmpty())) threads(1, unread = true) else emptyList(), null)
        }
        threadCalls += Triple(view, accountId, folderId)
        queries += query
        return page
    }

    override suspend fun thread(threadId: String): MailThread = MailThread(threadId)

    override suspend fun categories(): List<MailCategory> = emptyList()
}

private class FakeActionsApi : MailActionsApi {
    val synced = mutableListOf<Long?>()
    var failSync = false

    override suspend fun threadsBatch(body: ThreadBatchRequest) = MailBatchResult()

    override suspend fun messagesBatch(body: MessageBatchRequest) = MailBatchResult()

    override suspend fun markRead(body: MarkReadRequest) = MarkReadResult()

    override suspend fun semanticSearch(body: SemanticSearchRequest) = SemanticSearchResult()

    override suspend fun syncAll(): SyncResponse {
        if (failSync) throw java.io.IOException("offline")
        synced += null
        return SyncResponse()
    }

    override suspend fun syncAccount(accountId: Long): SyncResponse {
        if (failSync) throw java.io.IOException("offline")
        synced += accountId
        return SyncResponse()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MailListViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = FakeMailApi()
    private val actions = FakeActionsApi()
    private val live = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 16)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val categories = MutableStateFlow(true)
    private val dao = FakeCacheDao()

    private fun viewModel(filter: MailFilter = MailFilter()): MailListViewModel {
        val repo = MailRepository(api, actions, JsonCache(dao, DamailJson), io = dispatcher)
        return MailListViewModel(repo, live, filter, categories, saveCategories = { categories.value = it }, liveDebounceMillis = 500)
    }

    @Test
    fun `opening loads the list and the navigation data once`() = runTest(dispatcher) {
        val vm = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()
        val state = vm.state.value
        assertEquals(3, state.list.items.size)
        assertEquals(ListPhase.Ready, state.list.phase)
        assertEquals("Work", state.nav.accounts.first().name)
        assertEquals(1, api.threadCalls.size)
        assertEquals(1, api.accountsCalls)
        assertTrue(state.context.canSync)
    }

    @Test
    fun `a burst of live events refreshes the list and counters once`() = runTest(dispatcher) {
        val vm = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()
        repeat(5) { live.tryEmit(LiveEvent.NewMessages(accountId = 1, folderId = 10, count = 1)) }
        live.tryEmit(LiveEvent.MessagesUpdated(accountId = 1, folderId = 10))
        advanceTimeBy(400)
        assertEquals(1, api.threadCalls.size) // still debouncing
        advanceUntilIdle()
        assertEquals(2, api.threadCalls.size)
        assertEquals(2, api.accountsCalls)
        assertEquals(2, api.statsCalls)
    }

    @Test
    fun `events the list does not care about do not refresh it`() = runTest(dispatcher) {
        val vm = viewModel(MailFilter(view = null, accountId = 2))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()
        live.tryEmit(LiveEvent.NewMessages(accountId = 1, folderId = 10, count = 1)) // another mailbox
        live.tryEmit(LiveEvent.DraftsUpdated(accountId = 2, draftId = 1, status = "sent")) // not a mail event
        advanceUntilIdle()
        assertEquals(1, api.threadCalls.size)
        live.tryEmit(LiveEvent.FollowUpsUpdated(accountId = 2))
        advanceUntilIdle()
        assertEquals(2, api.threadCalls.size)
    }

    @Test
    fun `account status changes refresh the counters even when the list is elsewhere`() = runTest(dispatcher) {
        val vm = viewModel(MailFilter(view = null, accountId = 2))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()
        val accountsBefore = api.accountsCalls
        live.tryEmit(LiveEvent.AccountStatusChanged(accountId = 1, status = AccountStatus.Error, error = "x"))
        advanceUntilIdle()
        assertEquals(accountsBefore + 1, api.accountsCalls)
        assertEquals(1, api.threadCalls.size)
    }

    // ---- inbox tabs ----

    private fun TestScope.open(filter: MailFilter = MailFilter()): MailListViewModel = viewModel(filter).also { vm ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()
    }

    @Test
    fun `an inbox without categorized mail is one list`() = runTest(dispatcher) {
        val state = open().state.value
        assertNull(state.tabs)
        assertFalse(state.canHaveTabs)
        assertEquals(InboxTab.All, state.list.tab)
    }

    @Test
    fun `an inbox opens on primary, and directly so once the counters are on the device`() = runTest(dispatcher) {
        api.categories = mapOf("marketing" to CountPair(4, 2))
        assertEquals(InboxTab.Primary, open().state.value.tabs?.selected) // first run: the counters come from the server
        api.queries.clear()
        val vm = open()
        assertEquals(InboxTab.Primary, vm.state.value.list.tab)
        assertEquals(listOf<String?>(null), api.queries) // read once, not first as a plain list
    }

    @Test
    fun `other lists have no tabs`() = runTest(dispatcher) {
        api.categories = mapOf("marketing" to CountPair(4, 2))
        val state = open(MailFilter(view = MailView.Starred)).state.value
        assertNull(state.tabs)
        assertFalse(state.canHaveTabs)
    }

    @Test
    fun `list view is remembered and shows everything, categories brings the tabs back`() = runTest(dispatcher) {
        api.categories = mapOf("marketing" to CountPair(4, 2))
        val vm = open()
        vm.showCategories(false)
        advanceUntilIdle()
        assertFalse(categories.value)
        assertNull(vm.state.value.tabs)
        assertTrue(vm.state.value.canHaveTabs)
        assertEquals(InboxTab.All, vm.state.value.list.tab)
        assertNull(open().state.value.tabs) // also for the next inbox
        vm.showCategories(true)
        advanceUntilIdle()
        assertEquals(InboxTab.Primary, vm.state.value.tabs?.selected)
    }

    @Test
    fun `live events refresh the tab that is shown`() = runTest(dispatcher) {
        api.categories = mapOf("marketing" to CountPair(4, 2))
        val vm = open()
        vm.setTab(InboxTab.Promotions)
        advanceUntilIdle()
        api.queries.clear()
        live.tryEmit(LiveEvent.NewMessages(accountId = 1, folderId = 10, count = 1))
        advanceUntilIdle()
        assertEquals(listOf<String?>("category:marketing"), api.queries)
    }

    @Test
    fun `tabs with unread mail are dotted, the shown one and the whole inbox never`() = runTest(dispatcher) {
        api.categories = mapOf("marketing" to CountPair(4, 2), "finance" to CountPair(3, 0), "social" to CountPair(5, 1))
        // The counters include other folders: the unread social mail is not in the inbox.
        api.unreadIn = { "category:marketing" in it || "category:" !in it }
        val vm = open()
        assertEquals(setOf(InboxTab.Promotions), vm.state.value.tabs?.unread)
        assertTrue(api.probes.none { "finance" in it }) // the counters already rule it out
        vm.setTab(InboxTab.Promotions)
        advanceUntilIdle()
        assertEquals(setOf(InboxTab.Primary), vm.state.value.tabs?.unread)
        // Going back asks nothing again while the counters are the same.
        val asked = api.probes.size
        vm.setTab(InboxTab.Primary)
        advanceUntilIdle()
        assertEquals(asked, api.probes.size)
        api.categories = mapOf("marketing" to CountPair(4, 0), "social" to CountPair(5, 1))
        vm.refresh()
        advanceUntilIdle()
        assertEquals(emptySet<InboxTab>(), vm.state.value.tabs?.unread)
    }

    @Test
    fun `sync targets the mailbox of a scoped list, all mailboxes otherwise, and reports it`() = runTest(dispatcher) {
        val scoped = viewModel(MailFilter(view = null, accountId = 1))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { scoped.state.collect {} }
        advanceUntilIdle()
        scoped.events.test {
            scoped.sync()
            advanceUntilIdle()
            assertEquals(ListEvent.SyncStarted, awaitItem())
        }
        val all = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { all.state.collect {} }
        advanceUntilIdle()
        all.sync()
        advanceUntilIdle()
        assertEquals(listOf(1L, null), actions.synced)
        assertFalse(all.state.value.syncing)
    }

    @Test
    fun `the server status of a mailbox neither shows as syncing nor blocks a manual sync`() = runTest(dispatcher) {
        api.accountStatus = AccountStatus.Syncing
        val vm = viewModel(MailFilter(view = null, accountId = 1))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()
        assertFalse(vm.state.value.syncing)
        vm.sync()
        advanceUntilIdle()
        assertEquals(listOf<Long?>(1L), actions.synced)
        // The request is over (accepted), so nothing keeps spinning afterwards.
        assertFalse(vm.state.value.syncing)
    }

    @Test
    fun `the sync flag is cleared when the request fails`() = runTest(dispatcher) {
        actions.failSync = true
        val vm = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        assertFalse(vm.state.value.syncing)
    }
}

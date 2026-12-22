package app.damail.android.feature.mail.mailboxes

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.DamailJson
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.data.MailRepository
import app.damail.android.feature.mail.list.ListEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MailboxesViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dispatcher = UnconfinedTestDispatcher()
    private val api = NavMailApi()
    private val actions = SyncActionsApi()
    private val live = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 16)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.settings() =
        SettingsStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "settings.preferences_pb") })

    private fun TestScope.viewModel(settings: SettingsStore): MailboxesViewModel {
        // The repository's clock is the test's: "refreshed a moment ago" means virtual time.
        val repo = MailRepository(api, actions, JsonCache(FakeCacheDao(), DamailJson), io = dispatcher, clock = {
            START +
                testScheduler.currentTime
        })
        return MailboxesViewModel(repo, settings, live)
    }

    /** The store reads and writes files on its own threads: wait for the state, not for the scheduler. */
    private suspend fun MailboxesViewModel.awaitState(match: (MailboxesUiState) -> Boolean) = state.first(match)

    @Test fun `opening loads the navigation data once and the hidden mailboxes`() = runTest(dispatcher) {
        val store = settings()
        store.setHiddenMailboxes(setOf("view:junk"))
        val state = viewModel(store).awaitState { it.nav.ready && it.hidden != null }
        assertEquals(listOf("Work", "Home"), state.nav.accounts.map { it.name })
        assertEquals(setOf("view:junk"), state.hidden)
        assertEquals(1, api.accountsCalls.get())
        assertFalse(state.syncing)
    }

    @Test fun `quick taps all count and are stored`() = runTest(dispatcher) {
        val store = settings()
        val vm = viewModel(store)
        vm.awaitState { it.hidden != null }
        vm.setShown("view:junk", false)
        vm.setShown("view:risky", false)
        vm.setShown("view:sent", false)
        vm.setShown("view:junk", true)
        assertEquals(setOf("view:risky", "view:sent"), vm.awaitState { it.hidden?.size == 2 }.hidden)
        assertEquals(setOf("view:risky", "view:sent"), store.settings.first { it.hiddenMailboxes.size == 2 }.hiddenMailboxes)
    }

    @Test fun `a burst of live events refreshes the counters once, drafts included`() = runTest(dispatcher) {
        val vm = viewModel(settings())
        vm.awaitState { it.nav.ready }
        advanceTimeBy(20_000)
        repeat(3) { live.tryEmit(LiveEvent.NewMessages(accountId = 1, folderId = 10, count = 1)) }
        live.tryEmit(LiveEvent.DraftsUpdated(accountId = 1, draftId = 1, status = "draft"))
        advanceTimeBy(1_000)
        assertEquals(1, api.accountsCalls.get())
        advanceTimeBy(1_000)
        assertEquals(2, api.accountsCalls.get())
    }

    @Test fun `coming back refreshes the counters unless they are fresh`() = runTest(dispatcher) {
        val vm = viewModel(settings())
        vm.awaitState { it.nav.ready }
        vm.onResume()
        runCurrent()
        assertEquals(1, api.accountsCalls.get())
        advanceTimeBy(11_000)
        vm.onResume()
        runCurrent()
        assertEquals(2, api.accountsCalls.get())
    }

    @Test fun `syncing lasts until a mailbox reports a new sync time`() = runTest(dispatcher) {
        val vm = viewModel(settings())
        backgroundScope.launch { vm.state.collect {} }
        vm.awaitState { it.nav.ready }
        vm.sync()
        assertEquals(1, actions.syncs.get())
        assertTrue(vm.awaitState { it.syncing }.syncing)

        api.lastSyncAt = "2026-12-14T10:05:00.000Z"
        advanceTimeBy(2_000)
        live.tryEmit(LiveEvent.AccountStatusChanged(accountId = 1, status = AccountStatus.Idle, error = null))
        advanceTimeBy(2_000)
        assertFalse(vm.state.value.syncing)
        assertEquals("2026-12-14T10:05:00.000Z", vm.state.value.nav.accounts.first().lastSyncAt)
    }

    @Test fun `syncing ends by itself when no news arrives`() = runTest(dispatcher) {
        val vm = viewModel(settings())
        backgroundScope.launch { vm.state.collect {} }
        vm.awaitState { it.nav.ready }
        vm.sync()
        advanceTimeBy(MailboxesViewModel.SYNC_WAIT_MILLIS + 1)
        assertFalse(vm.state.value.syncing)
    }

    @Test fun `a refused sync is reported and does not keep the page syncing`() = runTest(dispatcher) {
        actions.failSync = true
        val vm = viewModel(settings())
        backgroundScope.launch { vm.state.collect {} }
        vm.awaitState { it.nav.ready }
        vm.events.test {
            vm.sync()
            assertTrue(awaitItem() is ListEvent.Failed)
        }
        assertFalse(vm.state.value.syncing)
    }

    private companion object {
        const val START = 1_000_000_000L
    }
}

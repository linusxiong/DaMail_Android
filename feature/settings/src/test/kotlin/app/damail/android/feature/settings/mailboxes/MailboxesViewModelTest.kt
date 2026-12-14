package app.damail.android.feature.settings.mailboxes

import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.MailboxSource
import app.damail.android.feature.settings.MainDispatcherRule
import app.damail.android.feature.settings.account
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

private class FakeSource : MailboxSource {
    val cache = MutableStateFlow<List<AccountSummary>?>(null)
    var accounts: List<AccountSummary> = emptyList()
    var loadError: DamailException? = null
    var syncError: DamailException? = null
    var loads = 0
    var loadDelayMillis = 0L
    val synced = ArrayList<Long>()
    var syncedAll = 0

    override fun cached(): Flow<List<AccountSummary>?> = cache

    override suspend fun load(): List<AccountSummary> {
        loads++
        delay(loadDelayMillis)
        loadError?.let { throw it }
        return accounts
    }

    override suspend fun syncAccount(accountId: Long) {
        syncError?.let { throw it }
        synced += accountId
    }

    override suspend fun syncAll() {
        syncError?.let { throw it }
        syncedAll++
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MailboxesViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val source = FakeSource()
    private val events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 8)

    private fun vm() = MailboxesViewModel(source, events, reloadDebounceMillis = 500)

    @Test
    fun `loads accounts from the network`() = runTest(main.dispatcher) {
        source.accounts = listOf(account(1), account(2, AccountStatus.Error, "auth failed"))
        val vm = vm()
        assertTrue(vm.state.value.loading)
        advanceUntilIdle()
        val state = vm.state.value
        assertFalse(state.loading)
        assertEquals(2, state.accounts.size)
        assertNull(state.error)
    }

    @Test
    fun `cached accounts show before the network answers`() = runTest(main.dispatcher) {
        source.cache.value = listOf(account(1))
        source.accounts = listOf(account(1), account(2))
        source.loadDelayMillis = 100
        val vm = vm()
        advanceTimeBy(1)
        assertEquals(1, vm.state.value.accounts.size)
        assertFalse(vm.state.value.loading)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.accounts.size)
    }

    @Test
    fun `a failed first load is an error with retry, a later failure keeps the data`() = runTest(main.dispatcher) {
        source.loadError = DamailException.Network(IOException("offline"))
        val vm = vm()
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.accounts.isEmpty())

        source.loadError = null
        source.accounts = listOf(account(1))
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(1, vm.state.value.accounts.size)

        source.loadError = DamailException.Http(500, "boom")
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(1, vm.state.value.accounts.size)
        assertTrue(vm.state.value.notice is MailboxNotice.Failed)
    }

    @Test
    fun `account status events update the row at once and reload the counters once`() = runTest(main.dispatcher) {
        source.accounts = listOf(account(1), account(2))
        val vm = vm()
        advanceUntilIdle()
        val loadsBefore = source.loads

        events.emit(LiveEvent.AccountStatusChanged(1, AccountStatus.Syncing, null))
        events.emit(LiveEvent.AccountStatusChanged(1, AccountStatus.Error, "timeout"))
        advanceTimeBy(1)
        val row = vm.state.value.accounts.first { it.id == 1L }
        assertEquals(AccountStatus.Error, row.status)
        assertEquals("timeout", row.lastError)
        assertEquals(AccountStatus.Idle, vm.state.value.accounts.first { it.id == 2L }.status)

        advanceUntilIdle()
        assertEquals(loadsBefore + 1, source.loads)
    }

    @Test
    fun `an unchanged status event keeps the same state instance`() = runTest(main.dispatcher) {
        source.accounts = listOf(account(1))
        val vm = vm()
        advanceUntilIdle()
        val before = vm.state.value
        events.emit(LiveEvent.AccountStatusChanged(1, AccountStatus.Idle, null))
        advanceTimeBy(1)
        assertTrue(before === vm.state.value)
        events.emit(LiveEvent.AccountStatusChanged(99, AccountStatus.Error, "unknown account"))
        advanceTimeBy(1)
        assertTrue(before === vm.state.value)
    }

    @Test
    fun `new mail events reload the list`() = runTest(main.dispatcher) {
        source.accounts = listOf(account(1, unread = 1))
        val vm = vm()
        advanceUntilIdle()
        source.accounts = listOf(account(1, unread = 4))
        events.emit(LiveEvent.NewMessages(1, 1, 3))
        advanceUntilIdle()
        assertEquals(4, vm.state.value.accounts.single().inboxUnread)
    }

    @Test
    fun `syncing one account is tracked while the request runs and reports success`() = runTest(main.dispatcher) {
        source.accounts = listOf(account(1))
        val vm = vm()
        advanceUntilIdle()
        vm.sync(1)
        assertTrue(1L in vm.state.value.syncing)
        advanceUntilIdle()
        assertTrue(vm.state.value.syncing.isEmpty())
        assertEquals(listOf(1L), source.synced)
        assertEquals(MailboxNotice.SyncStarted, vm.state.value.notice)
        vm.consumeNotice()
        assertNull(vm.state.value.notice)
    }

    @Test
    fun `a failing sync shows the error and clears the spinner`() = runTest(main.dispatcher) {
        source.accounts = listOf(account(1))
        val vm = vm()
        advanceUntilIdle()
        source.syncError = DamailException.Http(409, "Sync is disabled")
        vm.sync(1)
        advanceUntilIdle()
        assertTrue(vm.state.value.syncing.isEmpty())
        val notice = vm.state.value.notice as MailboxNotice.Failed
        assertEquals("Sync is disabled", notice.error.message)
    }

    @Test
    fun `sync all blocks repeats, then reloads`() = runTest(main.dispatcher) {
        source.accounts = listOf(account(1))
        val vm = vm()
        advanceUntilIdle()
        val loadsBefore = source.loads
        vm.syncAll()
        vm.syncAll()
        assertTrue(vm.state.value.syncingAll)
        advanceUntilIdle()
        assertFalse(vm.state.value.syncingAll)
        assertEquals(1, source.syncedAll)
        assertEquals(loadsBefore + 1, source.loads)
    }
}

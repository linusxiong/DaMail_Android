package app.damail.android.feature.assistant

import app.cash.turbine.test
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationListViewModelTest {
    private val gateway = FakeGateway()
    private lateinit var vm: ConversationListViewModel

    private val a = AssistantConversationSummary(1, "A", "2026-12-13T10:00:00Z")
    private val b = AssistantConversationSummary(2, "B", "2026-12-14T10:00:00Z")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        vm = ConversationListViewModel(gateway)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `loading until the first list arrives, then the conversations`() = runTest {
        vm.state.test {
            assertTrue(awaitItem().loading)
            gateway.list.value = listOf(b, a)
            val s = awaitItem()
            assertFalse(s.loading)
            assertEquals(listOf(b, a), s.conversations)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `an empty list is an empty state, not a spinner`() = runTest {
        vm.state.test {
            awaitItem()
            gateway.list.value = emptyList()
            val s = awaitItem()
            assertFalse(s.loading)
            assertEquals(emptyList<AssistantConversationSummary>(), s.conversations)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `refresh failure without a cache is an error`() = runTest {
        gateway.refreshError = DamailException.Network(IOException())
        vm.state.test {
            awaitItem()
            vm.refresh()
            val s = awaitItem()
            assertFalse(s.loading)
            assertNotNull(s.error)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `refresh failure with a cached list keeps showing it`() = runTest {
        gateway.list.value = listOf(a)
        gateway.refreshError = DamailException.Network(IOException())
        vm.state.test {
            assertEquals(listOf(a), awaitItem().conversations)
            vm.refresh()
            expectNoEvents()
            assertNull(vm.state.value.error)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `retrying after an error loads again`() = runTest {
        gateway.refreshError = DamailException.Network(IOException())
        vm.state.test {
            awaitItem()
            vm.refresh()
            assertNotNull(awaitItem().error)
            gateway.refreshError = null
            vm.refresh()
            assertEquals(2, gateway.refreshCalls)
            assertNull(awaitItem().error)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `rename and delete go to the gateway and show in the list`() = runTest {
        gateway.list.value = listOf(b, a)
        vm.state.test {
            awaitItem()
            vm.rename(1, "  Renamed ")
            assertEquals(listOf(1L to "Renamed"), gateway.renames)
            assertEquals("Renamed", awaitItem().conversations?.last()?.title)

            vm.delete(2)
            assertEquals(listOf(2L), gateway.deletes)
            assertEquals(listOf(1L), awaitItem().conversations?.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a refused rename is reported once`() = runTest {
        gateway.list.value = listOf(a)
        gateway.actionError = DamailException.Http(404, "Conversation not found")
        vm.state.test {
            awaitItem()
            vm.rename(1, "x")
            assertEquals("Conversation not found", awaitItem().actionError?.message)
            vm.dismissActionError()
            assertNull(awaitItem().actionError)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a refresh on its way is not started twice, and pull to refresh waits for it`() = runTest {
        val gate = CompletableDeferred<Unit>()
        gateway.refreshGate = gate
        vm.refresh()
        vm.refresh()
        assertEquals(1, gateway.refreshCalls)

        var pulled = false
        launch {
            vm.refreshNow()
            pulled = true
        }
        advanceUntilIdle()
        assertEquals(1, gateway.refreshCalls)
        assertFalse(pulled)

        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(pulled)

        // Coming back to the tab later fetches again.
        vm.refresh()
        assertEquals(2, gateway.refreshCalls)
    }
}

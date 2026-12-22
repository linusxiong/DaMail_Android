package app.damail.android.feature.mail.tabs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabIcon
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.MAX_INBOX_TABS
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.data.settings.TAB_PROMOTIONS
import app.damail.android.core.data.settings.TAB_TRANSACTIONS
import app.damail.android.core.data.settings.TAB_UPDATES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class InboxTabEditViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.settings() =
        SettingsStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "settings.preferences_pb") })

    private fun TestScope.viewModel(settings: SettingsStore, id: String?) =
        InboxTabEditViewModel(id, repository(TabsMailApi(), io = dispatcher), settings, backgroundScope)

    /** The store reads and writes files on its own threads: wait for the state, not for the scheduler. */
    private suspend fun InboxTabEditViewModel.await(match: (InboxTabEditState) -> Boolean = { true }) = state.filterNotNull().first(match)

    private suspend fun SettingsStore.await(match: (List<InboxTabSpec>) -> Boolean) = settings.first { match(it.inboxTabs) }.inboxTabs

    private fun List<InboxTabSpec>.tab(id: String) = first { it.id == id }

    @Test fun `a category moves here from the tab that has it, and back when it is unchecked`() = runTest(dispatcher) {
        val store = settings()
        val vm = viewModel(store, TAB_UPDATES)
        assertEquals(TAB_TRANSACTIONS, vm.await().ownerOfCategory("shipping")?.id)
        assertNull(vm.await().ownerOfCategory("work"))

        vm.setCategory("shipping", true)
        val moved = store.await { "shipping" in it.tab(TAB_UPDATES).categories }
        assertEquals(setOf("finance"), moved.tab(TAB_TRANSACTIONS).categories)
        assertEquals(DefaultInboxTabs.map { it.id }, moved.map { it.id })

        vm.setCategory("shipping", false)
        assertEquals(DefaultInboxTabs, store.await { "shipping" !in it.tab(TAB_UPDATES).categories })
    }

    @Test fun `a label belongs to one tab only`() = runTest(dispatcher) {
        val store = settings()
        store.setInboxTabs(DefaultInboxTabs.map { if (it.id == TAB_PROMOTIONS) it.copy(labels = setOf(1L, 2L)) else it })
        val vm = viewModel(store, TAB_UPDATES)
        assertEquals(TAB_PROMOTIONS, vm.await().ownerOfLabel(1L)?.id)
        vm.setLabel(1L, true)
        val tabs = store.await { 1L in it.tab(TAB_UPDATES).labels }
        assertEquals(setOf(2L), tabs.tab(TAB_PROMOTIONS).labels)
    }

    @Test fun `a default tab keeps following the language until it gets a name of its own`() = runTest(dispatcher) {
        val store = settings()
        val vm = viewModel(store, TAB_TRANSACTIONS)
        vm.await()
        vm.setName(" Money ", builtIn = "Transactions")
        assertEquals("Money", store.await { it.first().name != null }.first().name)
        // Emptied, or typed as it was: the translated name again.
        vm.setName("", builtIn = "Transactions")
        assertNull(vm.await().tab.name)
        vm.setName("Transactions", builtIn = "Transactions")
        assertNull(vm.await().tab.name)
        assertEquals(DefaultInboxTabs, store.await { it.first().name == null })
    }

    @Test fun `an emptied name goes back to the one the tab had`() = runTest(dispatcher) {
        val store = settings()
        store.setInboxTabs(DefaultInboxTabs + InboxTabSpec("x", "Travel"))
        val vm = viewModel(store, "x")
        vm.await()
        // Every step of deleting it is reported; the last letters left are not a new name.
        listOf("Trave", "Tr", "T", " ", "").forEach { vm.setName(it, builtIn = "") }
        assertEquals("Travel", vm.await().tab.name)
        vm.setColor(InboxTabColor.Red)
        assertEquals("Travel", store.await { it.last().color == InboxTabColor.Red }.last().name)
    }

    @Test fun `a new tab is stored only when it is complete and finished`() = runTest(dispatcher) {
        val store = settings()
        val vm = viewModel(store, null)
        val blank = vm.await()
        assertTrue(blank.isNew)
        assertEquals("a color no other tab has", InboxTabColor.Orange, blank.tab.color)
        assertFalse(blank.hasContent)
        assertFalse(vm.finish())

        vm.setName("Travel", builtIn = "")
        assertTrue(vm.await().hasContent)
        assertFalse("nothing is in it yet", vm.await().canFinish)
        vm.setCategory("shipping", true)
        vm.setLabel(2L, true)
        vm.setIcon(InboxTabIcon.Calendar)
        vm.setName("", builtIn = "")
        assertFalse("no name", vm.await().canFinish)
        vm.setName("Travel", builtIn = "")
        assertTrue(vm.await().canFinish)
        assertEquals(DefaultInboxTabs, store.settings.first().inboxTabs)

        assertTrue(vm.finish())
        assertFalse("a second tap", vm.finish())
        val tabs = store.await { it.size == 4 }
        val travel = tabs.last()
        assertEquals("Travel", travel.name)
        assertEquals(InboxTabIcon.Calendar, travel.icon)
        assertEquals(setOf("shipping") to setOf(2L), travel.categories to travel.labels)
        assertEquals(setOf("finance"), tabs.first().categories)
    }

    @Test fun `no tab is added to a full row`() = runTest(dispatcher) {
        val store = settings()
        store.setInboxTabs(List(MAX_INBOX_TABS) { InboxTabSpec("t$it", "Tab $it") })
        val vm = viewModel(store, null)
        vm.await()
        vm.setName("One more", builtIn = "")
        vm.setCategory("work", true)
        assertFalse(vm.await().canFinish)
        assertFalse(vm.finish())
    }

    @Test fun `deleting leaves the others alone`() = runTest(dispatcher) {
        val store = settings()
        val vm = viewModel(store, TAB_UPDATES)
        vm.await()
        assertTrue(vm.delete())
        assertFalse("a second tap", vm.delete())
        assertEquals(listOf(DefaultInboxTabs[0], DefaultInboxTabs[2]), store.await { it.size == 2 })
    }

    @Test fun `a tab that is gone says so`() = runTest(dispatcher) {
        assertTrue(viewModel(settings(), "gone").missing.first { it })
    }

    @Test fun `the last change before leaving is stored`() = runTest(dispatcher) {
        val store = settings()
        val vm = viewModel(store, TAB_UPDATES)
        vm.await()
        InboxTabIcon.entries.forEach(vm::setIcon)
        vm.setName("News", builtIn = "Updates")
        ViewModelStore().apply { put("vm", vm) }.clear()
        assertEquals(InboxTabIcon.entries.last(), store.await { it[1].name == "News" }[1].icon)
    }

    @Test fun `long names are cut between characters`() {
        assertEquals("a".repeat(20), shortened("a".repeat(25)))
        assertEquals("a".repeat(19), shortened("a".repeat(19) + "\uD83D\uDE80"))
        assertEquals("a".repeat(18) + "\uD83D\uDE80", shortened("a".repeat(18) + "\uD83D\uDE80x"))
        assertEquals("旅行", shortened("旅行"))
    }
}

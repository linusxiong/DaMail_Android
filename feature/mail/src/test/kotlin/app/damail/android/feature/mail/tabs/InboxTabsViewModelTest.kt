package app.damail.android.feature.mail.tabs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.MAX_INBOX_TABS
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.data.settings.TAB_PROMOTIONS
import app.damail.android.core.data.settings.TAB_TRANSACTIONS
import app.damail.android.core.data.settings.TAB_UPDATES
import app.damail.android.core.data.settings.withTab
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.search.SearchLang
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class InboxTabsViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dispatcher = UnconfinedTestDispatcher()
    private val api = TabsMailApi()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.settings() =
        SettingsStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "settings.preferences_pb") })

    private fun TestScope.viewModel(settings: SettingsStore, cache: FakeCacheDao = FakeCacheDao()) =
        InboxTabsViewModel(repository(api, cache, dispatcher), settings, backgroundScope)

    /** The store reads and writes files on its own threads: wait for the state, not for the scheduler. */
    private suspend fun InboxTabsViewModel.await(match: (InboxTabsUiState) -> Boolean) = state.filterNotNull().first(match)

    @Test fun `the defaults, with the names of what is in them`() = runTest(dispatcher) {
        val state = viewModel(settings()).await { it.nav.ready }
        assertTrue(state.enabled)
        assertTrue(state.isDefault)
        assertTrue(state.canAdd)
        assertEquals(listOf("Bills", "Shipping"), contentNames(state.tabs.first(), state.nav, SearchLang.En))
        val labelled = InboxTabSpec("x", "X", categories = setOf("work", "gone"), labels = setOf(2L, 99L))
        assertEquals(listOf("Work", "标签 2"), contentNames(labelled, state.nav, SearchLang.Zh))
    }

    @Test fun `a new order is stored, tabs it does not name stay behind`() = runTest(dispatcher) {
        val store = settings()
        val vm = viewModel(store)
        vm.await { true }
        vm.reorder(listOf(TAB_PROMOTIONS, TAB_TRANSACTIONS))
        val state = vm.await { !it.isDefault }
        assertEquals(listOf(TAB_PROMOTIONS, TAB_TRANSACTIONS, TAB_UPDATES), state.tabs.map { it.id })
        assertEquals(state.tabs, store.settings.first().inboxTabs)
    }

    @Test fun `restoring brings the three defaults back`() = runTest(dispatcher) {
        val store = settings()
        store.setInboxTabs(listOf(InboxTabSpec("x", "X", categories = setOf("finance"))))
        val vm = viewModel(store)
        assertFalse(vm.await { true }.isDefault)
        vm.restoreDefaults()
        assertEquals(DefaultInboxTabs, vm.await { it.isDefault }.tabs)
    }

    @Test fun `no more tabs than fit`() = runTest(dispatcher) {
        val store = settings()
        store.setInboxTabs(List(MAX_INBOX_TABS) { InboxTabSpec("t$it", "Tab $it", color = InboxTabColor.Red) })
        assertFalse(viewModel(store).await { true }.canAdd)
        store.setInboxTabs(List(MAX_INBOX_TABS - 1) { InboxTabSpec("t$it", "Tab $it") })
        assertTrue(viewModel(store).await { true }.canAdd)
    }

    @Test fun `the switch is stored`() = runTest(dispatcher) {
        val vm = viewModel(settings())
        vm.await { it.enabled }
        vm.setEnabled(false)
        assertFalse(vm.await { !it.enabled }.enabled)
    }

    @Test fun `without a network the names come from the phone`() = runTest(dispatcher) {
        val cache = FakeCacheDao()
        repository(api, cache, dispatcher).refreshNav(0)
        api.offline = true
        val store = settings()
        store.setInboxTabs(DefaultInboxTabs.withTab(InboxTabSpec("x", "X", labels = setOf(1L))))
        val state = viewModel(store, cache).await { it.nav.categories.isNotEmpty() }
        assertEquals(listOf("Label 1"), contentNames(state.tabs.last(), state.nav, SearchLang.En))
        assertEquals(7, categoryChoices(state.nav).size)
    }
}

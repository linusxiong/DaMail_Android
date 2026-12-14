package app.damail.android.feature.home

import app.cash.turbine.test
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.feature.home.overview.OverviewRepository
import app.damail.android.feature.home.overview.OverviewViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class OverviewViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun routes(server: TestServer) {
        server.get("/api/v1/stats", Fixtures.STATS)
        server.get("/api/v1/threads", Fixtures.threads("n1"))
        server.get("/api/v1/drafts", "[]")
        server.get("/api/v1/reports", "[]")
    }

    private fun viewModel(server: TestServer, events: MutableSharedFlow<LiveEvent> = MutableSharedFlow(extraBufferCapacity = 8)) =
        OverviewViewModel(
            OverviewRepository(server.api<MailApi>(), server.api<InsightsApi>(), server.cache, io = UnconfinedTestDispatcher()),
            username = flowOf("admin"),
            events = events,
            refreshDebounceMillis = 0,
        )

    @Test
    fun showsFreshDataAndTheUsernameAfterTheFirstRefresh() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            val vm = viewModel(server)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.stats == null || state.overview == null || state.refreshing) state = awaitItem()
                assertEquals("admin", state.username)
                assertEquals(3, state.stats.inboxUnreadTotal)
                assertEquals(listOf("n1"), state.overview.needsReply.map { it.threadId })
                assertNull(state.error)
                // The account in "error" status is surfaced for the fix-it banner.
                assertEquals(listOf("bob@local.test"), state.brokenAccounts)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun cachedDataIsShownWhileTheRefreshFails() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            // Warm the cache with one successful refresh, then break the server.
            OverviewRepository(server.api<MailApi>(), server.api<InsightsApi>(), server.cache, io = UnconfinedTestDispatcher()).refresh()
            server.get("/api/v1/stats", """{"error":"down"}""", code = 500)
            val vm = viewModel(server)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.stats == null || state.refreshing || state.error == null) state = awaitItem()
                assertTrue("cache stays visible", state.hasData)
                assertEquals(3, state.stats.inboxUnreadTotal)
                assertNotNull(state.error)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun newMailRefreshesTheOverview() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            val events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 8)
            val vm = viewModel(server, events)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.stats == null || state.refreshing) state = awaitItem()
                assertEquals(1, server.requestsTo("GET", "/api/v1/stats").size)

                server.get("/api/v1/stats", Fixtures.STATS.replace("\"inboxUnreadTotal\":3", "\"inboxUnreadTotal\":4"))
                events.emit(LiveEvent.NewMessages(accountId = 1, folderId = 1, count = 1))
                while (state.stats?.inboxUnreadTotal != 4) state = awaitItem()

                assertEquals(2, server.requestsTo("GET", "/api/v1/stats").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun readyEventsDoNotTriggerARefresh() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            val events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 8)
            val vm = viewModel(server, events)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.stats == null || state.refreshing) state = awaitItem()
                events.emit(LiveEvent.Ready)
                assertFalse(state.refreshing)
                assertEquals(1, server.requestsTo("GET", "/api/v1/stats").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }
}

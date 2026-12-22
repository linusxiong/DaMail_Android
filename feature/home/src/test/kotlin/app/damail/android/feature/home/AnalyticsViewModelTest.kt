package app.damail.android.feature.home

import app.cash.turbine.test
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.feature.home.analytics.AnalyticsRepository
import app.damail.android.feature.home.analytics.AnalyticsViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModelTest {
    @get:Rule val models = ViewModelRule()

    private fun repository(server: TestServer) = AnalyticsRepository(server.api<InsightsApi>(), server.cache, UnconfinedTestDispatcher())

    private fun serveRanges(server: TestServer) {
        server.respondWith("GET", "/api/v1/analytics") { request ->
            val days = request.url.queryParameter("days")!!.toInt()
            Fixtures.analytics(days, received = days)
        }
    }

    @Test
    fun loadsTheInitialRangeAndCachesItUnderItsOwnKey() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serveRanges(server)
            val vm = models.track(AnalyticsViewModel(repository(server), initialDays = 30))

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.analytics == null || state.refreshing) state = awaitItem()
                assertEquals(30, state.days)
                assertEquals(30, state.analytics?.totals?.received)
                assertEquals("30", server.requestsTo("GET", "/api/v1/analytics").single().url.queryParameter("days"))
                assertEquals(setOf("analytics:30"), server.dao.keys())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun switchingRangesShowsThatRangesData() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serveRanges(server)
            val vm = models.track(AnalyticsViewModel(repository(server), initialDays = 30))

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.analytics == null || state.refreshing) state = awaitItem()

                vm.selectRange(7)
                while (state.days != 7 || state.analytics?.days != 7 || state.refreshing) state = awaitItem()
                assertEquals(7, state.analytics?.totals?.received)
                assertEquals(listOf("30", "7"), server.requestsTo("GET", "/api/v1/analytics").map { it.url.queryParameter("days") })

                // Going back is instant: the first range is cached.
                vm.selectRange(30)
                state = awaitItem()
                while (state.days != 30 || state.analytics?.days != 30) state = awaitItem()
                assertEquals(setOf("analytics:30", "analytics:7"), server.dao.keys())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun theChartsStayUntilTheNewRangeArrives() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serveRanges(server)
            val vm = models.track(AnalyticsViewModel(repository(server), initialDays = 30))

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.analytics == null || state.refreshing) state = awaitItem()

                vm.selectRange(7)
                while (state.days != 7) state = awaitItem()
                assertEquals(30, state.analytics?.days)
                while (state.analytics?.days != 7) state = awaitItem()
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun selectingTheCurrentRangeDoesNotRefetch() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serveRanges(server)
            val vm = models.track(AnalyticsViewModel(repository(server), initialDays = 90))
            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.analytics == null || state.refreshing) state = awaitItem()
                vm.selectRange(90)
                assertEquals(1, server.requestsTo("GET", "/api/v1/analytics").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun aRangeThatFailsWithoutCacheShowsTheError() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/analytics", """{"error":"days must be 7 / 30 / 90 / 365"}""", code = 400)
            val vm = models.track(AnalyticsViewModel(repository(server), initialDays = 30))

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.error == null) state = awaitItem()
                assertNull(state.analytics)
                assertTrue(!state.loading)
                val error = state.error as DamailException.Http
                assertEquals(400, error.status)

                // Retry after the server recovers.
                serveRanges(server)
                vm.retry()
                while (state.analytics == null) state = awaitItem()
                assertNotNull(state.analytics)
                assertNull(vm.state.value.error)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun cachedRangeStaysWhenTheRefreshFails() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            serveRanges(server)
            repository(server).refresh(30)
            server.get("/api/v1/analytics", """{"error":"down"}""", code = 500)
            val vm = models.track(AnalyticsViewModel(repository(server), initialDays = 30))

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.analytics == null || state.refreshing || state.error == null) state = awaitItem()
                assertEquals(30, state.analytics?.totals?.received)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }
}

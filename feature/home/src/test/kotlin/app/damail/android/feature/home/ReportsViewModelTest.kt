package app.damail.android.feature.home

import app.cash.turbine.test
import app.damail.android.core.model.ReportKind
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.feature.home.reports.ReportDetailViewModel
import app.damail.android.feature.home.reports.ReportsNotice
import app.damail.android.feature.home.reports.ReportsRepository
import app.damail.android.feature.home.reports.ReportsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ReportsViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun repository(server: TestServer) = ReportsRepository(server.api<InsightsApi>(), server.cache, UnconfinedTestDispatcher())

    private val today = { LocalDate.of(2026, 12, 14) }

    @Test
    fun kindFilterNarrowsTheCachedList() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get(
                "/api/v1/reports",
                "[${Fixtures.reportSummary(3)},${Fixtures.reportSummary(2, "weekly")},${Fixtures.reportSummary(1)}]",
            )
            val vm = ReportsViewModel(repository(server), today)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.reports == null || state.refreshing) state = awaitItem()
                assertEquals(listOf(3L, 2L, 1L), state.reports.map { it.id })

                vm.selectKind(ReportKind.Weekly)
                while (state.kind != ReportKind.Weekly) state = awaitItem()
                assertEquals(listOf(2L), state.reports!!.map { it.id })

                vm.selectKind(null)
                while (state.kind != null) state = awaitItem()
                assertEquals(3, state.reports?.size)
                // Filtering is local: one list request in total.
                assertEquals(1, server.requestsTo("GET", "/api/v1/reports").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun generatingTheCurrentPeriodSendsTodayAndReportsTheNewId() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports", "[]")
            server.respond("POST", "/api/admin/reports/generate", Fixtures.report(9))
            val vm = ReportsViewModel(repository(server), today)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.reports == null) state = awaitItem()

                vm.generate(ReportKind.Daily, current = true)
                while (state.notice == null) state = awaitItem()

                assertEquals(ReportsNotice.Generated(9), state.notice)
                assertEquals(
                    """{"kind":"daily","date":"2026-12-14"}""",
                    server.requestsTo("POST", "/api/admin/reports/generate").single().body?.utf8(),
                )
                assertTrue("generating flag is cleared", !vm.state.value.generating)
                vm.noticeShown()
                while (state.notice != null) state = awaitItem()
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun generatingFailureIsReportedOnceAndTheListStaysUsable() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports", "[${Fixtures.reportSummary(1)}]")
            server.respond("POST", "/api/admin/reports/generate", """{"error":"already being generated"}""", code = 400)
            val vm = ReportsViewModel(repository(server), today)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.reports == null) state = awaitItem()

                vm.generate(ReportKind.Weekly, current = false)
                while (state.notice == null) state = awaitItem()

                val failure = (state.notice as ReportsNotice.Failed).error as DamailException.Http
                assertEquals("already being generated", failure.message)
                assertEquals("""{"kind":"weekly"}""", server.requestsTo("POST", "/api/admin/reports/generate").single().body?.utf8())
                assertEquals(1, state.reports?.size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun detailShowsTheReportAndDeletingClosesIt() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports/4", Fixtures.report(4))
            server.respond("DELETE", "/api/admin/reports/4", """{"ok":true}""")
            val vm = ReportDetailViewModel(repository(server), 4)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.report == null || state.refreshing) state = awaitItem()
                assertEquals("Report 4", state.report.title)

                vm.delete()
                while (!state.deleted) state = awaitItem()
                assertNull(state.deleteError)
                assertEquals(1, server.requestsTo("DELETE", "/api/admin/reports/4").size)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun detailDeleteFailureIsReportedAndKeepsTheReport() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports/4", Fixtures.report(4))
            server.respond("DELETE", "/api/admin/reports/4", """{"error":"nope"}""", code = 500)
            val vm = ReportDetailViewModel(repository(server), 4)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.report == null || state.refreshing) state = awaitItem()

                vm.delete()
                while (state.deleteError == null) state = awaitItem()

                assertEquals("nope", state.deleteError.message)
                assertTrue(!state.deleted)
                assertEquals(4L, state.report?.id)
                vm.errorShown()
                while (state.deleteError != null) state = awaitItem()
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun detailWithoutCacheAndServerErrorShowsTheError() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports/4", """{"error":"not found"}""", code = 404)
            val vm = ReportDetailViewModel(repository(server), 4)

            vm.state.test(timeout = 10.seconds) {
                var state = awaitItem()
                while (state.error == null) state = awaitItem()
                assertNull(state.report)
                assertTrue(!state.loading)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }
}

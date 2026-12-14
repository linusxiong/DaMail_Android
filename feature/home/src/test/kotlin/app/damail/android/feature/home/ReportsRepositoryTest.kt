package app.damail.android.feature.home

import app.damail.android.core.model.ReportKind
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.feature.home.reports.ReportsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ReportsRepositoryTest {
    private fun repository(server: TestServer) = ReportsRepository(server.api<InsightsApi>(), server.cache, UnconfinedTestDispatcher())

    @Test
    fun listIsCachedNewestFirstAsTheServerSendsIt() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports", "[${Fixtures.reportSummary(2)},${Fixtures.reportSummary(1, kind = "weekly")}]")
            val repo = repository(server)

            repo.refreshList()

            val list = repo.observeList().first()!!
            assertEquals(listOf(2L, 1L), list.map { it.id })
            assertEquals(ReportKind.Weekly, list.last().kind)
            assertEquals("200", server.requestsTo("GET", "/api/v1/reports").single().url.queryParameter("limit"))
        }
    }

    @Test
    fun unknownReportKindsFallBackInsteadOfBreakingTheList() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports", "[${Fixtures.reportSummary(3, kind = "monthly")}]")
            val repo = repository(server)

            repo.refreshList()

            assertEquals(ReportKind.Daily, repo.observeList().first()!!.single().kind)
        }
    }

    @Test
    fun generateSendsTheKindAndDateAndCachesTheReport() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get(
                "/api/v1/reports",
                "[${Fixtures.reportSummary(1, periodStart = "2026-12-12T00:00:00.000Z", periodEnd = "2026-12-13T00:00:00.000Z")}]",
            )
            server.respond("POST", "/api/admin/reports/generate", Fixtures.report(2))
            val repo = repository(server)
            repo.refreshList()

            val report = repo.generate(ReportKind.Weekly, date = "2026-12-14")

            val request = server.requestsTo("POST", "/api/admin/reports/generate").single()
            assertEquals("1", request.headers["x-damail"])
            assertEquals("""{"kind":"weekly","date":"2026-12-14"}""", request.body?.utf8())
            assertEquals(2L, report.id)
            assertEquals(2L, repo.observeReport(2).first()?.id)
            // The new period sorts to the top of the cached list without refetching it.
            assertEquals(listOf(2L, 1L), repo.observeList().first()!!.map { it.id })
            assertEquals(7, repo.observeList().first()!!.first().received)
            assertEquals(1, server.requestsTo("GET", "/api/v1/reports").size)
        }
    }

    @Test
    fun generatingTheLastFullPeriodOmitsTheDate() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respond("POST", "/api/admin/reports/generate", Fixtures.report(4))

            repository(server).generate(ReportKind.Daily, date = null)

            assertEquals("""{"kind":"daily"}""", server.requestsTo("POST", "/api/admin/reports/generate").single().body?.utf8())
        }
    }

    @Test
    fun generatingTheSamePeriodAgainReplacesItsRow() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respond("POST", "/api/admin/reports/generate", Fixtures.report(2))
            val repo = repository(server)

            repo.generate(ReportKind.Daily, null)
            repo.generate(ReportKind.Daily, null)

            assertEquals(listOf(2L), repo.observeList().first()!!.map { it.id })
        }
    }

    @Test
    fun generateFailureSurfacesTheServerMessageAndLeavesTheCacheAlone() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respond("POST", "/api/admin/reports/generate", """{"error":"This period has not started yet"}""", code = 400)
            val repo = repository(server)

            try {
                repo.generate(ReportKind.Daily, "2027-01-01")
                fail("expected a failure")
            } catch (e: DamailException.Http) {
                assertEquals("This period has not started yet", e.message)
            }
            assertNull(repo.observeList().first())
        }
    }

    @Test
    fun deleteRemovesTheReportAndItsRow() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports", "[${Fixtures.reportSummary(2)},${Fixtures.reportSummary(1)}]")
            server.get("/api/v1/reports/2", Fixtures.report(2))
            server.respond("DELETE", "/api/admin/reports/2", """{"ok":true}""")
            val repo = repository(server)
            repo.refreshList()
            repo.refreshReport(2)

            repo.delete(2)

            assertEquals(listOf(1L), repo.observeList().first()!!.map { it.id })
            assertNull(repo.observeReport(2).first())
            assertEquals("1", server.requestsTo("DELETE", "/api/admin/reports/2").single().headers["x-damail"])
        }
    }

    @Test
    fun failedDeleteKeepsTheReport() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports", "[${Fixtures.reportSummary(2)}]")
            server.respond("DELETE", "/api/admin/reports/2", """{"error":"session required"}""", code = 403)
            val repo = repository(server)
            repo.refreshList()

            try {
                repo.delete(2)
                fail("expected a failure")
            } catch (e: DamailException.Http) {
                assertEquals(403, e.status)
            }
            assertTrue(repo.observeList().first()!!.any { it.id == 2L })
        }
    }

    @Test
    fun reportDetailParsesBillsAndTheBrief() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/v1/reports/7", Fixtures.report(7, summary = "Two bills due"))
            val repo = repository(server)

            repo.refreshReport(7)

            val report = repo.observeReport(7).first()!!
            assertEquals("Two bills due", report.summary)
            assertEquals("$12.50", report.data.bills.single().amount)
            assertEquals("2026-12-20", report.data.bills.single().dueDate)
            assertEquals(2, report.data.drafts.pending)
        }
    }
}

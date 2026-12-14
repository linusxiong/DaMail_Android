package app.damail.android.feature.home

import app.damail.android.core.model.MailStats
import app.damail.android.core.model.OverviewData
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.InsightsApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.feature.home.overview.NEEDS_REPLY_QUERY
import app.damail.android.feature.home.overview.OverviewRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class OverviewRepositoryTest {
    private val now = Instant.parse("2026-12-14T10:00:00Z")

    private fun repository(server: TestServer) =
        OverviewRepository(server.api<MailApi>(), server.api<InsightsApi>(), server.cache, { now }, UnconfinedTestDispatcher())

    private fun routes(server: TestServer, reportEnd: String = "2026-12-14T00:00:00.000Z") {
        server.get("/api/v1/stats", Fixtures.STATS)
        server.respondWith("GET", "/api/v1/threads") { request ->
            if (request.url.queryParameter("view") ==
                "important"
            ) {
                Fixtures.threads("imp1")
            } else {
                Fixtures.threads("n1", "n2", "n3", next = "more")
            }
        }
        server.get("/api/v1/drafts", """[{"id":1},{"id":2}]""")
        server.get("/api/v1/reports", "[${Fixtures.reportSummary(5, periodEnd = reportEnd)}]")
        server.get("/api/v1/reports/5", Fixtures.report(5, periodEnd = reportEnd))
    }

    @Test
    fun refreshCachesCountersListsAndTheLatestReport() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            val repo = repository(server)

            repo.refresh()

            val stats = repo.stats.first()
            assertEquals(3, stats?.inboxUnreadTotal)
            val overview = repo.overview.first()
            assertNotNull(overview)
            assertEquals(3, overview!!.needsReplyCount)
            assertTrue("a cursor means there is more than was counted", overview.needsReplyMore)
            assertEquals(listOf("n1", "n2", "n3"), overview.needsReply.map { it.threadId })
            assertEquals(listOf("imp1"), overview.important.map { it.threadId })
            assertEquals(2, overview.pendingApprovals)
            assertEquals(5L, overview.dailyReport?.id)
            assertEquals("- Quiet day", overview.dailyReport?.summary)
            assertEquals("Invoice", overview.dailyReport?.bills?.single()?.subject)
        }
    }

    @Test
    fun needsReplyAndImportantListsUseTheWebQueries() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            repository(server).refresh()

            val queries = server.requestsTo("GET", "/api/v1/threads").associate {
                it.url.queryParameter("view") to
                    it.url.queryParameter("q")
            }
            assertEquals(NEEDS_REPLY_QUERY, queries["inbox"])
            assertEquals("is:unread", queries["important"])
            assertEquals("daily", server.requestsTo("GET", "/api/v1/reports").single().url.queryParameter("kind"))
        }
    }

    @Test
    fun aReportOlderThanTwoDaysIsNotToday() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server, reportEnd = "2026-12-11T00:00:00.000Z")
            val repo = repository(server)

            repo.refresh()

            assertNull(repo.overview.first()?.dailyReport)
            assertTrue("old report is not even downloaded", server.requestsTo("GET", "/api/v1/reports/5").isEmpty())
        }
    }

    @Test
    fun optionalPartsFailingDoesNotFailTheOverview() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            server.get("/api/v1/drafts", """{"error":"forbidden"}""", code = 403)
            server.get("/api/v1/reports", """{"error":"forbidden"}""", code = 403)
            val repo = repository(server)

            repo.refresh()

            val overview = repo.overview.first()!!
            assertEquals(0, overview.pendingApprovals)
            assertNull(overview.dailyReport)
            assertEquals(3, overview.needsReplyCount)
        }
    }

    @Test
    fun whenOnePartFailsTheOtherIsStillCachedAndTheErrorIsThrown() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            server.get("/api/v1/stats", """{"error":"database down"}""", code = 500)
            val repo = repository(server)

            try {
                repo.refresh()
                fail("expected the failure to surface")
            } catch (e: DamailException.Http) {
                assertEquals(500, e.status)
                assertEquals("database down", e.message)
            }

            assertNull(repo.stats.first())
            assertEquals(3, repo.overview.first()?.needsReplyCount)
        }
    }

    @Test
    fun cachedDataStaysReadableAfterAFailedRefresh() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            val repo = repository(server)
            repo.refresh()
            server.get("/api/v1/stats", "{}", code = 503)
            server.get("/api/v1/threads", "{}", code = 503)

            try {
                repo.refresh()
                fail("expected a failure")
            } catch (_: DamailException) {
            }

            assertEquals(3, repo.stats.first()?.inboxUnreadTotal)
            assertEquals(3, repo.overview.first<OverviewData?>()?.needsReplyCount)
        }
    }

    @Test
    fun statsUseTheSharedCacheKey() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            routes(server)
            repository(server).refresh()

            assertEquals(setOf("stats", "overview"), server.dao.keys())
            assertEquals(1, server.cache.get("stats", MailStats.serializer())?.accounts?.count { it.email.startsWith("bob") })
        }
    }
}

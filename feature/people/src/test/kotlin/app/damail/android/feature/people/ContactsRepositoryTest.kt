package app.damail.android.feature.people

import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.PeopleApi
import app.damail.android.feature.people.contacts.ContactQuery
import app.damail.android.feature.people.contacts.ContactSort
import app.damail.android.feature.people.contacts.ContactsRepository
import app.damail.android.feature.people.contacts.matchedIgnorePattern
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ContactsRepositoryTest {
    private fun repository(server: TestServer) = ContactsRepository(server.api<PeopleApi>(), server.cache, UnconfinedTestDispatcher())

    @Test
    fun firstPageOfTheDefaultListIsFetchedWithPagingAndCached() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get(
                "/api/admin/contacts",
                Fixtures.contacts(2, Fixtures.contact("ann@example.com", "Ann"), Fixtures.contact("bo@example.com")),
            )
            val repo = repository(server)

            val page = repo.load(ContactQuery(), offset = 0)

            val request = server.requestsTo("GET", "/api/admin/contacts").single()
            assertEquals("count", request.url.queryParameter("sort"))
            assertEquals("50", request.url.queryParameter("limit"))
            assertEquals("0", request.url.queryParameter("offset"))
            assertNull(request.url.queryParameter("q"))
            assertNull(request.url.queryParameter("ignored"))
            assertEquals(2, page.total)
            assertEquals(listOf("ann@example.com", "bo@example.com"), repo.observeFirstPage().first()?.items?.map { it.address })
        }
    }

    @Test
    fun searchAndFiltersGoToTheServerAndAreNotCached() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.get("/api/admin/contacts", Fixtures.contacts(0))
            val repo = repository(server)

            repo.load(ContactQuery(text = " ann ", sort = ContactSort.Recent, ignoredOnly = true), offset = 100, limit = 25)

            val request = server.requestsTo("GET", "/api/admin/contacts").single()
            assertEquals("ann", request.url.queryParameter("q"))
            assertEquals("recent", request.url.queryParameter("sort"))
            assertEquals("1", request.url.queryParameter("ignored"))
            assertEquals("25", request.url.queryParameter("limit"))
            assertEquals("100", request.url.queryParameter("offset"))
            assertNull(repo.observeFirstPage().first())
        }
    }

    @Test
    fun laterPagesDoNotOverwriteTheCachedFirstPage() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respondWith("GET", "/api/admin/contacts") { request ->
                if (request.url.queryParameter("offset") ==
                    "0"
                ) {
                    Fixtures.contacts(2, Fixtures.contact("a@example.com"))
                } else {
                    Fixtures.contacts(2, Fixtures.contact("b@example.com"))
                }
            }
            val repo = repository(server)
            repo.load(ContactQuery(), 0)
            repo.load(ContactQuery(), 1)

            assertEquals(listOf("a@example.com"), repo.observeFirstPage().first()?.items?.map { it.address })
        }
    }

    @Test
    fun aliasIsSavedWithTheAddressInThePath() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respond("PUT", "/api/admin/contacts/ann@example.com/alias", """{"address":"ann@example.com","alias":"Aunt"}""")

            val result = repository(server).setAlias("ann@example.com", " Aunt ")

            val request = server.requestsTo("PUT", "/api/admin/contacts/ann@example.com/alias").single()
            assertEquals("1", request.headers["x-damail"])
            assertEquals("""{"alias":"Aunt"}""", request.body?.utf8())
            assertEquals("Aunt", result.alias)
        }
    }

    @Test
    fun clearingAnAliasSendsAnEmptyString() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respond("PUT", "/api/admin/contacts/ann@example.com/alias", """{"address":"ann@example.com","alias":null}""")

            val result = repository(server).setAlias("ann@example.com", "")

            assertEquals("""{"alias":""}""", server.requests.single().body?.utf8())
            assertNull(result.alias)
        }
    }

    @Test
    fun ignoreAndUnignoreUseTheAdminEndpoints() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respond("POST", "/api/admin/ignored-senders", """{"pattern":"ann@example.com","removedInsights":4}""")
            server.respond("DELETE", "/api/admin/ignored-senders/@example.com", """{"pattern":"@example.com"}""")
            val repo = repository(server)

            val ignored = repo.ignore("ann@example.com")
            val freed = repo.unignore("@example.com")

            assertEquals(4, ignored.removedInsights)
            assertEquals("""{"pattern":"ann@example.com"}""", server.requestsTo("POST", "/api/admin/ignored-senders").single().body?.utf8())
            assertEquals("@example.com", freed.pattern)
        }
    }

    @Test
    fun serverRejectionKeepsItsMessage() = runTest(timeout = 30.seconds) {
        TestServer().use { server ->
            server.respond("POST", "/api/admin/ignored-senders", """{"error":"Enter an email address or a domain"}""", code = 400)
            try {
                repository(server).ignore("nonsense")
                fail("expected a failure")
            } catch (e: DamailException.Http) {
                assertEquals(400, e.status)
                assertEquals("Enter an email address or a domain", e.message)
            }
        }
    }

    @Test
    fun ignorePatternMatchingCoversAddressAndParentDomains() {
        val patterns = setOf("ann@example.com", "@news.example.org")
        assertEquals("ann@example.com", matchedIgnorePattern("Ann@Example.com", patterns))
        assertEquals("@news.example.org", matchedIgnorePattern("bob@news.example.org", patterns))
        assertEquals("@news.example.org", matchedIgnorePattern("bob@eu.news.example.org", patterns))
        assertNull(matchedIgnorePattern("bob@example.org", patterns))
        assertNull(matchedIgnorePattern("bob@example.com", patterns))
        assertNull(matchedIgnorePattern("no-at-sign", patterns))
    }
}

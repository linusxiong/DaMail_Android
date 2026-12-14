package app.damail.android.feature.settings

import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.network.CookiePersistence
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.ServerUrlSource
import app.damail.android.core.network.SessionCookieJar
import app.damail.android.core.network.api.AuthApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.api.SettingsApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cookie
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Request shape of the settings endpoints against a MockWebServer (path, method, headers, body, parsing, errors). */
class SettingsRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val network =
            DamailNetwork(
                serverUrl = ServerUrlSource { server.url("/") },
                cookieJar = SessionCookieJar(
                    object : CookiePersistence {
                        override fun load(): List<Cookie> = emptyList()

                        override fun save(cookies: List<Cookie>) = Unit
                    },
                ),
                locale = { "en" },
                userAgent = "test",
            )
        repository =
            SettingsRepository(
                network.service<MailApi>(),
                network.service<SettingsApi>(),
                network.service<AuthApi>(),
                JsonCache(FakeCacheDao(), DamailJson),
            )
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `accounts are fetched, cached under the shared key and observable`() = runTest {
        val body =
            """[{"id":1,"name":"Alice","email":"alice@example.com","status":"idle","inboxUnread":3,"messageCount":9,"future":true}]"""
        server.enqueue(MockResponse.Builder().body(body).addHeader("Content-Type", "application/json").build())
        assertNull(repository.cached().first())
        val accounts = repository.load()
        assertEquals("/api/v1/accounts", server.takeRequest().url.encodedPath)
        assertEquals(3, accounts.single().inboxUnread)
        assertEquals(accounts, repository.cached().first())
    }

    @Test
    fun `inbox asks for the first page of the inbox view and parses the thread rows`() = runTest {
        val body =
            """
            {"items":[
              {"threadId":"1:abc123","latestMessageId":42,"subject":"Invoice","snippet":"Please find","from":{"name":"Billing","address":"billing@example.com"},
               "participants":["Billing"],"lastDate":"2026-12-14T10:00:00.000Z","messageCount":2,"unread":true,"flagged":false,"hasAttachments":true,
               "hasNeedsReply":false,"hasReplyDismissed":false,"accountIds":[1,2],"insight":null,"labels":[],"copyThreadIds":["2:def456"],"risk":"suspicious"},
              {"threadId":"5f09e0c1-8002-4b34-abc6-49301e1ac2a7","latestMessageId":41,"subject":"Hello","snippet":"","from":{"name":null,"address":null},
               "participants":[],"lastDate":"2026-12-14T09:00:00.000Z","messageCount":1,"unread":false,"flagged":false,"hasAttachments":false,
               "hasNeedsReply":false,"hasReplyDismissed":false,"accountIds":[1],"insight":{"category":"personal","priority":"low"},"labels":[]}
            ],"nextCursor":"abc"}
            """.trimIndent()
        server.enqueue(MockResponse.Builder().body(body).addHeader("Content-Type", "application/json").build())
        val threads = repository.inbox()
        val request = server.takeRequest()
        assertEquals("/api/v1/threads", request.url.encodedPath)
        assertEquals("inbox", request.url.queryParameter("view"))
        assertEquals("50", request.url.queryParameter("limit"))
        assertEquals(listOf("1:abc123", "5f09e0c1-8002-4b34-abc6-49301e1ac2a7"), threads.map { it.threadId })
        assertEquals(listOf("2:def456"), threads[0].copyThreadIds)
        assertEquals(42L, threads[0].latestMessageId)
        assertTrue(threads[0].unread && !threads[1].unread)
    }

    @Test
    fun `sync one account is a POST with the CSRF header and no body`() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"ok":true}""").addHeader("Content-Type", "application/json").build())
        repository.syncAccount(7)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/admin/accounts/7/sync", request.url.encodedPath)
        assertEquals("1", request.headers["x-damail"])
        assertEquals("en", request.headers["x-damail-locale"])
    }

    @Test
    fun `sync all is a POST to the collection`() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"count":2}""").addHeader("Content-Type", "application/json").build())
        repository.syncAll()
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/admin/accounts/sync", request.url.encodedPath)
    }

    @Test
    fun `update status parses the server answer and refresh adds the query`() = runTest {
        val body =
            """
            {"enabled":true,"repo":"example/damail","checkedAt":"2026-12-14T10:00:00.000Z","error":null,"extra":1,
             "latest":{"tag":"v1.2.0","name":"v1.2.0","url":"https://github.com/example/damail/releases/tag/v1.2.0",
                       "publishedAt":null,"body":"notes"}}
            """.trimIndent()
        server.enqueue(MockResponse.Builder().body(body).addHeader("Content-Type", "application/json").build())
        val status = repository.status(refresh = true)
        assertEquals("v1.2.0", status.latest?.tag)
        assertEquals("2026-12-14T10:00:00.000Z", status.checkedAt)
        assertNull(status.error)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/admin/updates", request.url.encodedPath)
        assertEquals("1", request.url.queryParameter("refresh"))

        server.enqueue(
            MockResponse.Builder().body(
                """{"enabled":false,"repo":"","latest":null,"checkedAt":null,"error":null}""",
            ).addHeader("Content-Type", "application/json").build(),
        )
        assertTrue(!repository.status(refresh = false).enabled)
        assertNull(server.takeRequest().url.queryParameter("refresh"))
    }

    @Test
    fun `setting the locale sends the tag as JSON`() = runTest {
        server.enqueue(
            MockResponse.Builder().body(
                """{"id":1,"username":"admin","locale":"en"}""",
            ).addHeader("Content-Type", "application/json").build(),
        )
        repository.set("en")
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/auth/locale", request.url.encodedPath)
        assertEquals("""{"locale":"en"}""", request.body?.utf8())
    }

    @Test
    fun `server errors carry the localized message`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(409).body("""{"error":"Sync is disabled"}""").addHeader("Content-Type", "application/json").build(),
        )
        try {
            repository.syncAll()
            fail("expected an exception")
        } catch (e: DamailException.Http) {
            assertEquals(409, e.status)
            assertEquals("Sync is disabled", e.message)
        }
        assertNotNull(server.takeRequest())
    }
}

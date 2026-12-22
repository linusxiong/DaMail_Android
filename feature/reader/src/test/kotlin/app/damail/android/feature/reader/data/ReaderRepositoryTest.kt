package app.damail.android.feature.reader.data

import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.LabelChange
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MessageAction
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.api.ReaderApi
import app.damail.android.core.network.api.TranslateOutcome
import app.damail.android.feature.reader.FakeCacheDao
import app.damail.android.feature.reader.message
import app.damail.android.feature.reader.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** The real Retrofit stack against MockWebServer: paths, bodies, headers, parsing and error mapping. */
class ReaderRepositoryTest {
    private val server = MockWebServer()
    private val dao = FakeCacheDao()
    private lateinit var repo: NetworkReaderRepository

    @Before fun setUp() {
        server.start()
        val retrofit =
            Retrofit
                .Builder()
                .baseUrl(server.url("/"))
                .client(OkHttpClient())
                .addConverterFactory(DamailJson.asConverterFactory("application/json".toMediaType()))
                .build()
        repo =
            NetworkReaderRepository(
                retrofit.create(MailApi::class.java),
                retrofit.create(ReaderApi::class.java),
                JsonCache(dao, DamailJson),
                Dispatchers.Unconfined,
            )
    }

    @After fun tearDown() = server.close()

    private fun json(body: String, code: Int = 200, vararg headers: Pair<String, String>) {
        val builder = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body)
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        server.enqueue(builder.build())
    }

    private fun body(request: mockwebserver3.RecordedRequest): JsonObject = Json.parseToJsonElement(request.body!!.utf8()).jsonObject

    private val threadJson = DamailJson.encodeToString(MailThread.serializer(), thread(message(1), message(2, seen = false)))

    @Test fun `refresh fetches the thread and stores it for the cache observer`() = runBlocking {
        json(threadJson)
        val fetched = repo.refresh("t1")
        assertEquals(2, fetched.messages.size)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/threads/t1", request.url.encodedPath)
        val cached = repo.observe("t1").first()
        assertEquals(fetched, cached)
        assertTrue("thread:t1" in dao.entries.value)
    }

    @Test fun `prefetching fetches a thread once and never fails`() = runBlocking {
        json("""{"error":"down"}""", 500)
        repo.prefetch("t1")
        assertNull(repo.observe("t1").first())
        json(threadJson)
        repo.prefetch("t1")
        assertEquals(2, repo.observe("t1").first()?.messages?.size)
        // Cached: opening it refreshes it, there is no need to ask twice.
        repo.prefetch("t1")
        assertEquals(2, server.requestCount)
    }

    @Test fun `folders and labels come from the cache of the mail list`() = runBlocking {
        assertNull(repo.cachedFolders(1))
        assertNull(repo.cachedLabels())
        val folders = """[{"id":1,"accountId":1,"path":"INBOX","name":"INBOX"},{"id":2,"accountId":2,"path":"INBOX","name":"INBOX"}]"""
        dao.put(app.damail.android.core.data.cache.CacheEntry("folders", folders, 0))
        dao.put(app.damail.android.core.data.cache.CacheEntry("labels", "[]", 0))
        assertEquals(listOf(1L), repo.cachedFolders(1)?.map { it.id })
        assertNull(repo.cachedFolders(3))
        assertEquals(emptyList<Any>(), repo.cachedLabels())
        assertEquals(0, server.requestCount)
    }

    @Test fun `observe is empty until something is cached and ignores unreadable entries`() = runBlocking {
        assertNull(repo.observe("t1").first())
        dao.put(app.damail.android.core.data.cache.CacheEntry("thread:t1", "{not json", 0))
        assertNull(repo.observe("t1").first())
    }

    @Test fun `a missing thread drops its cache entry and fails with the server text`() = runBlocking {
        json(threadJson)
        repo.refresh("t1")
        json("""{"error":"not found"}""", 404)
        try {
            repo.refresh("t1")
            fail("expected a failure")
        } catch (e: DamailException.Http) {
            assertEquals(404, e.status)
            assertEquals("not found", e.message)
        }
        assertNull(repo.observe("t1").first())
    }

    @Test fun `an expired session surfaces as unauthorized`() = runBlocking {
        json("""{"error":"expired"}""", 401)
        try {
            repo.refresh("t1")
            fail("expected a failure")
        } catch (e: DamailException.Unauthorized) {
            // expected
        }
    }

    @Test fun `batch actions send the wire names and an optional folder`() = runBlocking {
        json("""{"updated":2}""")
        json("""{"moved":1,"destination":"Work"}""")
        repo.act(listOf(1, 2), MessageAction.DismissNeedsReply, null)
        val move = repo.act(listOf(3), MessageAction.Move, 9)
        val first = server.takeRequest()
        assertEquals("POST", first.method)
        assertEquals("/api/v1/messages/batch", first.url.encodedPath)
        assertEquals(listOf("1", "2"), body(first)["ids"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("dismiss_needs_reply", body(first)["action"]!!.jsonPrimitive.content)
        assertNull(body(first)["folderId"])
        val second = body(server.takeRequest())
        assertEquals("move", second["action"]!!.jsonPrimitive.content)
        assertEquals("9", second["folderId"]!!.jsonPrimitive.content)
        assertEquals("Work", move.destination)
    }

    @Test fun `labels are added or removed with the ids the server expects`() = runBlocking {
        json("""[{"id":5,"name":"Bills","names":{"en":"Bills"},"color":"gold"}]""")
        val labels = repo.setLabels(11, LabelChange(add = listOf(5)))
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v1/messages/11/labels", request.url.encodedPath)
        assertEquals(listOf("5"), body(request)["add"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertNull(body(request)["remove"])
        assertEquals("Bills", labels.single().name)
    }

    @Test fun `follow-ups send either a time or done, and can be cleared`() = runBlocking {
        json("""{"id":1,"status":"open","dueAt":"2026-12-20T10:00:00.000Z"}""")
        json("""{"id":1,"status":"done","dueAt":null}""")
        json("""{"ok":true}""")
        val open = repo.remindAt(4, "2026-12-20T10:00:00Z")
        repo.stopWaiting(4)
        repo.clearFollowUp(4)
        assertEquals("2026-12-20T10:00:00Z", body(server.takeRequest())["dueAt"]!!.jsonPrimitive.content)
        assertEquals("true", body(server.takeRequest())["done"]!!.jsonPrimitive.content)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/api/v1/messages/4/follow-up", delete.url.encodedPath)
        assertEquals("open", open.status.name.lowercase())
    }

    @Test fun `translation returns the saved text`() = runBlocking {
        json("""{"language":"English","subject":"Hi","body":"Hello","html":null,"model":"m","createdAt":"2026-12-14T10:00:00Z"}""")
        val outcome = repo.translate(7, force = true)
        assertEquals("Hello", (outcome as TranslateOutcome.Done).translation.body)
        val request = server.takeRequest()
        assertEquals("/api/v1/messages/7/translate", request.url.encodedPath)
        assertEquals("true", body(request)["force"]!!.jsonPrimitive.content)
    }

    @Test fun `a full AI queue is a busy outcome with the retry delay`() = runBlocking {
        json("""{"error":"AI queue is full"}""", 503, "Retry-After" to "45")
        val busy = repo.translate(7, force = false) as TranslateOutcome.Busy
        assertEquals(45, busy.retryAfterSeconds)
        assertEquals("AI queue is full", busy.message)
    }

    @Test fun `retry-after falls back to 30 seconds and is capped`() = runBlocking {
        json("""{"error":"busy"}""", 503)
        json("""{"error":"busy"}""", 503, "Retry-After" to "99999")
        json("""{"error":"busy"}""", 503, "Retry-After" to "Wed, 21 Oct 2026 07:28:00 GMT")
        assertEquals(30, (repo.translate(1, false) as TranslateOutcome.Busy).retryAfterSeconds)
        assertEquals(300, (repo.translate(1, false) as TranslateOutcome.Busy).retryAfterSeconds)
        assertEquals(30, (repo.translate(1, false) as TranslateOutcome.Busy).retryAfterSeconds)
    }

    @Test fun `other translation errors are ordinary failures`() = runBlocking {
        json("""{"error":"AI is off"}""", 400)
        try {
            repo.translate(7, false)
            fail("expected a failure")
        } catch (e: DamailException.Http) {
            assertEquals("AI is off", e.message)
            assertEquals(400, e.status)
        }
    }

    @Test fun `reanalyze is accepted with 202 and unsubscribe parses the result`() = runBlocking {
        json("""{"queued":true}""", 202)
        repo.reanalyze(3)
        assertEquals("/api/v1/messages/3/reanalyze", server.takeRequest().url.encodedPath)
        json("""{"method":"link","status":"opened","message":"ok","url":"https://example.com/unsub"}""")
        val result = repo.unsubscribe(3)
        assertEquals("link", result.method)
        assertEquals("https://example.com/unsub", result.url)
        assertEquals("/api/v1/messages/3/unsubscribe", server.takeRequest().url.encodedPath)
    }

    @Test fun `folders are limited to the messages mailbox`() = runBlocking {
        json(
            """[{"id":1,"accountId":1,"path":"INBOX","name":"INBOX","specialUse":"\\Inbox"},{"id":2,"accountId":2,"path":"INBOX","name":"INBOX"},{"id":3,"accountId":1,"path":"Work","name":"Work"}]""",
        )
        assertEquals(listOf(1L, 3L), repo.folders(1).map { it.id })
        assertNotNull(server.takeRequest())
    }
}

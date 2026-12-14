package app.damail.android.core.data.drafts

import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.Address
import app.damail.android.core.model.BodyFormat
import app.damail.android.core.model.DraftFields
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.network.CookiePersistence
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.ServerUrlSource
import app.damail.android.core.network.SessionCookieJar
import app.damail.android.core.network.api.DraftsApi
import app.damail.android.core.network.api.MailApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cookie
import okio.Buffer
import okio.Source
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DraftRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repo: DraftRepository
    private val dao = MemoryDao()

    @Before
    fun setUp() {
        server.start()
        val network = DamailNetwork(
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
        repo =
            DraftRepository(network.service<DraftsApi>(), network.service<MailApi>(), JsonCache(dao, DamailJson), conflictRetryDelayMs = 0)
    }

    @After
    fun tearDown() = server.close()

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("content-type", "application/json").body(body).build()

    private val draftJson = """{"id":5,"accountId":1,"status":"draft","revision":2,"to":[{"address":"a@example.com"}],"attachments":[]}"""

    private val fields = DraftFields(
        accountId = 1,
        to = listOf(Address(name = "Ann", address = "ann@example.com")),
        subject = "Hi",
        body = "text",
        bodyHtml = null,
    )

    @Test
    fun `saving sends every field with explicit nulls and the session headers`() = runTest {
        server.enqueue(json(draftJson))
        val saved = repo.update(5, fields)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/drafts/5", request.url.encodedPath)
        assertEquals("1", request.headers["x-damail"])
        assertEquals("en", request.headers["x-damail-locale"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals(JsonNull, body["fromAddress"])
        assertEquals(JsonNull, body["bodyHtml"])
        assertEquals(JsonNull, body["followUpDays"])
        assertEquals("[]", body["cc"].toString())
        assertEquals("""[{"name":"Ann","address":"ann@example.com"}]""", body["to"].toString())
        assertEquals("rich", body["bodyFormat"].toString().trim('"'))
        assertEquals(2, saved.revision)
        assertEquals(DraftStatus.Draft, saved.status)
    }

    @Test
    fun `an html source body and a sending alias are written as given`() = runTest {
        server.enqueue(json(draftJson))
        repo.update(
            5,
            fields.copy(bodyHtml = "<b>x</b>", bodyFormat = BodyFormat.Html, fromAddress = "alias@example.com", followUpDays = 3),
        )
        val body = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("<b>x</b>", body["bodyHtml"].toString().trim('"'))
        assertEquals("html", body["bodyFormat"].toString().trim('"'))
        assertEquals("alias@example.com", body["fromAddress"].toString().trim('"'))
        assertEquals("3", body["followUpDays"].toString())
    }

    @Test
    fun `a conflict is retried and a persistent one is reported`() = runTest {
        server.enqueue(json("""{"error":"changed"}""", 409))
        server.enqueue(json(draftJson))
        assertEquals(2, repo.update(5, fields).revision)
        assertEquals(2, server.requestCount)

        repeat(3) { server.enqueue(json("""{"error":"busy"}""", 409)) }
        try {
            repo.update(5, fields)
            fail("expected a conflict")
        } catch (e: DamailException.Http) {
            assertEquals(409, e.status)
            assertEquals("busy", e.message)
        }
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `an upload is a multipart request with a file part streamed from the source`() = runTest {
        server.enqueue(
            json(
                """{"id":5,"accountId":1,"status":"draft","revision":3,"attachments":[{"path":"5/x-a.txt","filename":"a.txt","contentType":"text/plain","size":11}]}""",
            ),
        )
        val progress = mutableListOf<Pair<Long, Long>>()
        val draft = repo.upload(5, TextSource("a.txt", "text/plain", "hello world")) { sent, total -> progress += sent to total }
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/drafts/5/attachments", request.url.encodedPath)
        assertEquals("1", request.headers["x-damail"])
        val contentType = request.headers["content-type"]!!
        assertTrue(contentType, contentType.startsWith("multipart/form-data; boundary="))
        val boundary = contentType.substringAfter("boundary=")
        val body = request.body!!.utf8()
        assertTrue(body.startsWith("--$boundary"))
        assertTrue(body, body.contains("Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\""))
        assertTrue(body, body.contains("Content-Type: text/plain"))
        assertTrue(body, body.contains("\r\n\r\nhello world\r\n--$boundary--"))
        // The size is known up front, so the server can refuse a too large file before reading it.
        assertNotNull(request.headers["content-length"])
        assertEquals(11L, progress.last().first)
        assertEquals(11L, progress.last().second)
        assertEquals("a.txt", draft.attachments.single().filename)
    }

    @Test
    fun `a file without a known type is sent as octet-stream`() = runTest {
        server.enqueue(json(draftJson))
        repo.upload(5, TextSource("blob", "", "x"))
        val body = server.takeRequest().body!!.utf8()
        assertTrue(body, body.contains("Content-Type: application/octet-stream"))
    }

    @Test
    fun `a refused upload surfaces the server message`() = runTest {
        server.enqueue(json("""{"error":"Request body too large"}""", 413))
        try {
            repo.upload(5, TextSource("big.bin", "application/octet-stream", "x"))
            fail("expected an error")
        } catch (e: DamailException.Http) {
            assertEquals(413, e.status)
            assertEquals("Request body too large", e.message)
        }
    }

    @Test
    fun `send carries the reviewed revision and an ISO time, nothing else`() = runTest {
        server.enqueue(json(draftJson.replace("draft", "queued")))
        repo.send(5, revision = 4, sendAtIso = "2026-12-15T08:00:00Z")
        val request = server.takeRequest()
        assertEquals("/api/v1/drafts/5/send", request.url.encodedPath)
        assertEquals(
            JsonObject(
                mapOf(
                    "sendAt" to kotlinx.serialization.json.JsonPrimitive("2026-12-15T08:00:00Z"),
                    "revision" to kotlinx.serialization.json.JsonPrimitive(4),
                ),
            ),
            Json.parseToJsonElement(request.body!!.utf8()),
        )
    }

    @Test
    fun `cancel and reject use their routes and reject drops a blank reason`() = runTest {
        server.enqueue(json(draftJson))
        repo.cancel(5)
        assertEquals("/api/v1/drafts/5/cancel", server.takeRequest().url.encodedPath)

        server.enqueue(json(draftJson))
        repo.reject(5, "  not now ")
        assertEquals("""{"reason":"not now"}""", server.takeRequest().body!!.utf8())

        server.enqueue(json(draftJson))
        repo.reject(5, " ")
        assertEquals("{}", server.takeRequest().body!!.utf8())
    }

    @Test
    fun `creating a reply sends the mode and the source message`() = runTest {
        server.enqueue(json(draftJson, 201))
        repo.create(
            app.damail.android.core.model.DraftCreateRequest(
                mode = app.damail.android.core.model.ComposeMode.ReplyAll,
                sourceMessageId = 12,
            ),
        )
        val body = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals("replyAll", body["mode"].toString().trim('"'))
        assertEquals("12", body["sourceMessageId"].toString())
        assertNull(body["accountId"])
    }

    @Test
    fun `the outbox is two requests merged newest first and cached`() = runTest {
        server.enqueue(
            json(
                """[{"id":1,"accountId":1,"status":"pending","updatedAt":"2026-12-14T10:00:00.000Z"},{"id":2,"accountId":1,"status":"draft","updatedAt":"2026-12-14T12:00:00.000Z"}]""",
            ),
        )
        server.enqueue(json("""[{"id":3,"accountId":1,"status":"sent","updatedAt":"2026-12-14T11:00:00.000Z"}]"""))
        val list = repo.refreshOutbox()
        assertEquals(listOf(2L, 3L, 1L), list.map { it.id })
        val paths = (1..2).map { server.takeRequest().url }.sortedBy { it.queryParameter("status") }
        assertEquals("draft,pending,queued,sending,failed,rejected", paths[0].queryParameter("status"))
        assertEquals("200", paths[0].queryParameter("limit"))
        assertEquals("sent", paths[1].queryParameter("status"))
        assertEquals("20", paths[1].queryParameter("limit"))
        assertEquals(
            listOf(2L, 3L, 1L),
            dao.get("drafts")?.let {
                DamailJson.decodeFromString<List<app.damail.android.core.model.DraftSummary>>(it.json)
            }?.map { it.id },
        )
    }

    @Test
    fun `contacts are not requested for a blank query`() = runTest {
        assertTrue(repo.contacts("  ").isEmpty())
        assertEquals(0, server.requestCount)
        server.enqueue(json("""[{"name":"Ann","address":"ann@example.com","alias":"A"}]"""))
        assertEquals("A", repo.contacts("an").single().alias)
        assertEquals("an", server.takeRequest().url.queryParameter("q"))
    }

    @Test
    fun `signatures keep only mailboxes that have one`() = runTest {
        server.enqueue(
            json("""[{"id":1,"signatureHtml":"<p>S</p>","imapHost":"x"},{"id":2,"signatureHtml":null},{"id":3,"signatureHtml":"  "}]"""),
        )
        assertEquals(mapOf(1L to "<p>S</p>"), repo.signatures())
    }

    private class TextSource(override val name: String, override val mimeType: String, private val text: String) : UploadSource {
        override val size: Long = text.toByteArray().size.toLong()

        override fun open(): Source = Buffer().writeUtf8(text)
    }

    private class MemoryDao : CacheDao {
        private val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

        override suspend fun get(key: String) = entries.value[key]

        override fun observe(key: String): Flow<CacheEntry?> = entries.map { it[key] }

        override suspend fun put(entry: CacheEntry) {
            entries.value = entries.value + (entry.key to entry)
        }

        override suspend fun delete(key: String) {
            entries.value = entries.value - key
        }

        override suspend fun deletePrefix(prefix: String) = Unit

        override suspend fun deleteOlderThan(before: Long) = Unit

        override suspend fun clear() {
            entries.value = emptyMap()
        }
    }
}

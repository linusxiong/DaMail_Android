package app.damail.android.feature.assistant

import app.cash.turbine.test
import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AssistantChatRequest
import app.damail.android.core.model.AssistantConversation
import app.damail.android.core.model.AssistantConversationList
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.AssistantApi
import app.damail.android.core.network.api.AssistantStream
import app.damail.android.core.network.api.MailApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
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

/** In-memory stand-in for the Room table behind [JsonCache]. */
private class MemoryCacheDao : CacheDao {
    val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

    override suspend fun get(key: String) = entries.value[key]

    override fun observe(key: String): Flow<CacheEntry?> = entries.map { it[key] }

    override suspend fun put(entry: CacheEntry) {
        entries.value = entries.value + (entry.key to entry)
    }

    override suspend fun delete(key: String) {
        entries.value = entries.value - key
    }

    override suspend fun deletePrefix(prefix: String) {
        entries.value = entries.value.filterKeys { !it.startsWith(prefix) }
    }

    override suspend fun deleteOlderThan(before: Long) = Unit

    override suspend fun clear() {
        entries.value = emptyMap()
    }
}

class AssistantRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var dao: MemoryCacheDao
    private lateinit var repo: AssistantRepository

    private val a = AssistantConversationSummary(1, "A", "2026-12-13T10:00:00Z")
    private val b = AssistantConversationSummary(2, "B", "2026-12-14T10:00:00Z")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        // The real client rewrites the placeholder host to the instance; do the same for the mock server.
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val r = chain.request()
                    val url = r.url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
                    chain.proceed(r.newBuilder().url(url).build())
                }.build()
        val retrofit =
            Retrofit
                .Builder()
                .baseUrl("http://damail.invalid/")
                .client(client)
                .addConverterFactory(DamailJson.asConverterFactory("application/json".toMediaType()))
                .build()
        dao = MemoryCacheDao()
        repo =
            AssistantRepository(
                api = retrofit.create(AssistantApi::class.java),
                mail = retrofit.create(MailApi::class.java),
                stream = AssistantStream(client, DamailJson),
                cache = JsonCache(dao, DamailJson),
                io = Dispatchers.Unconfined,
                now = { NOW },
            )
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun sse(vararg events: String) = MockResponse
        .Builder()
        .code(200)
        .addHeader("Content-Type", "text/event-stream")
        .body(events.joinToString("") { "data: $it\n\n" })
        .build()

    private fun seedList(vararg items: AssistantConversationSummary) = runBlocking {
        dao.put(
            CacheEntry(
                AssistantRepository.LIST_KEY,
                DamailJson.encodeToString(AssistantConversationList.serializer(), AssistantConversationList(items.toList())),
                0,
            ),
        )
    }

    private fun listInCache(): List<AssistantConversationSummary>? = dao.entries.value[AssistantRepository.LIST_KEY]?.let {
        DamailJson.decodeFromString(AssistantConversationList.serializer(), it.json).items
    }

    // ---- excerpts ----

    private fun seedConversation(updatedAt: String, answer: String) = runBlocking {
        repo.saveConversation(
            AssistantConversation(1, "A", listOf(AssistantMessage(AssistantRole.Assistant, answer)), updatedAt),
        )
    }

    @Test
    fun `an excerpt comes from the cached conversation while that is as new as the list says`() = runBlocking {
        seedConversation(a.updatedAt, "Two **bills** are due [#4].")
        assertEquals("Two bills are due.", repo.excerpt(a))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an outdated copy is fetched again and kept for opening the conversation`() = runBlocking {
        seedConversation("2026-12-01T10:00:00Z", "Old")
        server.enqueue(
            json("""{"id":1,"title":"A","updatedAt":"${a.updatedAt}","messages":[{"role":"assistant","content":"New"}]}"""),
        )
        assertEquals("New", repo.excerpt(a))
        assertEquals("/api/admin/assistant/conversations/1", server.takeRequest().url.encodedPath)
        assertEquals("New", repo.excerpt(a))
        assertEquals("the second time it is in the cache", 1, server.requestCount)
        assertEquals("New", repo.cachedConversation(1)?.messages?.single()?.content)
    }

    @Test
    fun `when the server cannot be asked the old copy is shown, or nothing`() = runBlocking {
        server.enqueue(json("""{"error":"Boom"}""", 500))
        assertNull(repo.excerpt(a))
        seedConversation("2026-12-01T10:00:00Z", "Old")
        server.enqueue(json("""{"error":"Boom"}""", 500))
        assertEquals("Old", repo.excerpt(a))
    }

    // ---- list ----

    @Test
    fun `refreshing writes the list to the cache and observers see it`() = runBlocking {
        repo.observeConversations().test {
            assertNull(awaitItem())
            server.enqueue(
                json(
                    """{"items":[{"id":2,"title":"B","updatedAt":"2026-12-14T10:00:00Z"},{"id":1,"title":"A","updatedAt":"2026-12-13T10:00:00Z"}]}""",
                ),
            )
            repo.refreshConversations()
            assertEquals(listOf(2L, 1L), awaitItem()?.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals("/api/admin/assistant/conversations", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a failed refresh leaves the cached list alone and reports the server text`() = runBlocking {
        seedList(b, a)
        server.enqueue(json("""{"error":"Boom"}""", 500))
        try {
            repo.refreshConversations()
            fail()
        } catch (e: DamailException.Http) {
            assertEquals("Boom", e.message)
        }
        assertEquals(listOf(b, a), listInCache())
    }

    @Test
    fun `an expired session is reported as unauthorized`() = runBlocking {
        server.enqueue(json("""{"error":"Sign in"}""", 401))
        try {
            repo.refreshConversations()
            fail()
        } catch (e: DamailException.Unauthorized) {
            // expected
        }
    }

    @Test
    fun `rename shows the new title at once and keeps the title the server stored`() = runBlocking {
        seedList(b, a)
        server.enqueue(json("""{"id":1,"title":"Trimmed"}"""))
        val stored = repo.rename(1, "  Trimmed  ")
        assertEquals("Trimmed", stored)
        assertEquals(listOf("B", "Trimmed"), listInCache()?.map { it.title })
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("""{"title":"  Trimmed  "}""", request.body!!.utf8())
    }

    @Test
    fun `a refused rename puts the old title back`() = runBlocking {
        seedList(b, a)
        server.enqueue(json("""{"error":"Conversation not found"}""", 404))
        try {
            repo.rename(1, "New")
            fail()
        } catch (e: DamailException.Http) {
            assertEquals(404, e.status)
        }
        assertEquals(listOf(b, a), listInCache())
    }

    @Test
    fun `delete removes the row and the cached conversation`() = runBlocking {
        seedList(b, a)
        repo.saveConversation(AssistantConversation(1, "A"))
        server.enqueue(json("""{"ok":true}"""))
        repo.delete(1)
        assertEquals(listOf(b), listInCache())
        assertNull(repo.cachedConversation(1))
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test
    fun `a refused delete brings the row back`() = runBlocking {
        seedList(b, a)
        server.enqueue(json("""{"error":"No"}""", 500))
        try {
            repo.delete(1)
            fail()
        } catch (e: DamailException.Http) {
            // expected
        }
        assertEquals(listOf(b, a), listInCache())
    }

    // ---- one conversation ----

    @Test
    fun `fetching a conversation caches it for the next visit`() = runBlocking {
        server.enqueue(
            json(
                """{"id":3,"title":"T","updatedAt":"x","messages":[{"role":"user","content":"hi"},{"role":"assistant","content":"hello"}]}""",
            ),
        )
        assertNull(repo.cachedConversation(3))
        val fetched = repo.fetchConversation(3)
        assertEquals(listOf("hi", "hello"), fetched.messages.map { it.content })
        assertEquals(fetched, repo.cachedConversation(3))
        assertEquals("/api/admin/assistant/conversations/3", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a deleted conversation is a 404 with the server text`() = runBlocking {
        server.enqueue(json("""{"error":"Conversation not found"}""", 404))
        try {
            repo.fetchConversation(9)
            fail()
        } catch (e: DamailException.Http) {
            assertEquals(404, e.status)
            assertEquals("Conversation not found", e.message)
        }
    }

    // ---- chat ----

    @Test
    fun `a new conversation appears at the top of the cached list and takes its generated title`() = runBlocking {
        seedList(b, a)
        server.enqueue(
            sse(
                """{"type":"conversation","id":3,"title":"What bills?"}""",
                """{"type":"title","id":3,"title":"Bills due"}""",
                """{"type":"text","delta":"Two."}""",
                """{"type":"done"}""",
            ),
        )
        val events = repo.chat(AssistantChatRequest("What bills?")).toList()
        assertEquals(4, events.size)
        assertTrue(events[0] is AssistantEvent.Conversation)
        assertEquals(listOf(3L, 2L, 1L), listInCache()?.map { it.id })
        assertEquals("Bills due", listInCache()?.first()?.title)
        assertEquals(NOW, listInCache()?.first()?.updatedAt)
    }

    @Test
    fun `asking in an existing conversation moves it to the top and keeps its title`() = runBlocking {
        seedList(b, a)
        server.enqueue(sse("""{"type":"conversation","id":1,"title":"A"}""", """{"type":"done"}"""))
        repo.chat(AssistantChatRequest("more", conversationId = 1)).toList()
        assertEquals(listOf(1L, 2L), listInCache()?.map { it.id })
        assertEquals("A", listInCache()?.first()?.title)
    }

    @Test
    fun `chat works before the list was ever fetched`() = runBlocking {
        server.enqueue(sse("""{"type":"conversation","id":3,"title":"t"}""", """{"type":"error","message":"AI is not enabled"}"""))
        val events = repo.chat(AssistantChatRequest("hi")).toList()
        assertEquals(AssistantEvent.Error("AI is not enabled"), events.last())
        // Nothing was cached, so nothing is invented: the first list fetch brings the new conversation.
        assertNull(listInCache())
    }

    @Test
    fun `a rejected chat request fails with the http error`() = runBlocking {
        server.enqueue(json("""{"error":"Message cannot be empty"}""", 400))
        try {
            repo.chat(AssistantChatRequest("hi")).toList()
            fail()
        } catch (e: DamailException.Http) {
            assertEquals(400, e.status)
            assertEquals("Message cannot be empty", e.message)
        }
    }

    // ---- models, mail ----

    @Test
    fun `models are cached after fetching`() = runBlocking {
        assertNull(repo.cachedModels())
        server.enqueue(
            json(
                """{"channels":[{"id":"c1","name":"Main","provider":"anthropic","models":["m1"]}],"default":{"channelId":"c1","model":"m1","provider":"anthropic","effort":null}}""",
            ),
        )
        val fetched = repo.fetchModels()
        assertEquals(fetched, repo.cachedModels())
    }

    @Test
    fun `the thread subject comes from the thread endpoint`() = runBlocking {
        server.enqueue(json("""{"threadId":"th-1","subject":"Invoice December","messages":[]}"""))
        assertEquals("Invoice December", repo.threadSubject("th-1"))
        assertEquals("/api/v1/threads/th-1", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a cited email is looked up once`() = runBlocking {
        server.enqueue(json("""{"id":77,"threadId":"th-77","subject":"S"}"""))
        assertNull(repo.knownCited(77))
        assertEquals("th-77", repo.cited(77).threadId)
        assertEquals("th-77", repo.cited(77).threadId)
        assertEquals("th-77", repo.knownCited(77)?.threadId)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a missing cited email fails and is not remembered`() = runBlocking {
        server.enqueue(json("""{"error":"not found"}""", 404))
        server.enqueue(json("""{"id":77,"threadId":"th-77"}"""))
        try {
            repo.cited(77)
            fail()
        } catch (e: DamailException.Http) {
            assertEquals(404, e.status)
        }
        assertEquals("th-77", repo.cited(77).threadId)
    }

    @Test
    fun `the saved conversation round trips with its messages`() = runBlocking {
        val conversation =
            AssistantConversation(4, "T", listOf(AssistantMessage(AssistantRole.User, "q"), AssistantMessage(AssistantRole.Assistant, "a")))
        repo.saveConversation(conversation)
        assertNotNull(dao.entries.value[AssistantRepository.conversationKey(4)])
        assertEquals(conversation, repo.cachedConversation(4))
    }

    private companion object {
        const val NOW = "2026-12-14T12:00:00Z"
    }
}

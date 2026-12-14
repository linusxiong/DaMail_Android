package app.damail.android.core.network.api

import app.damail.android.core.model.AssistantEffort
import app.damail.android.core.model.AssistantRenameRequest
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.model.AssistantStepStatus
import app.damail.android.core.network.DamailJson
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class AssistantApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: AssistantApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api =
            Retrofit
                .Builder()
                .baseUrl(server.url("/"))
                .client(OkHttpClient())
                .addConverterFactory(DamailJson.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(AssistantApi::class.java)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String) = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()

    @Test
    fun `models decode channels and the default with its effort`() = runBlocking {
        server.enqueue(
            json(
                """{"channels":[{"id":"c1","name":"Main","provider":"openai","models":["gpt-a","gpt-b"],"extra":1}],
                    "default":{"channelId":"c1","model":"gpt-a","provider":"openai","effort":"high"}}""",
            ),
        )
        val models = api.models()
        assertEquals("/api/admin/assistant/models", server.takeRequest().url.encodedPath)
        assertEquals(listOf("gpt-a", "gpt-b"), models.channels.single().models)
        assertEquals("openai", models.channels.single().provider)
        assertEquals(AssistantEffort.High, models.default.effort)
    }

    @Test
    fun `models without channels and an unset default`() = runBlocking {
        server.enqueue(json("""{"channels":[],"default":{"channelId":null,"model":"claude-x","provider":"anthropic","effort":null}}"""))
        val models = api.models()
        assertEquals(emptyList<Any>(), models.channels)
        assertNull(models.default.channelId)
        assertNull(models.default.effort)
        assertEquals("claude-x", models.default.model)
    }

    @Test
    fun `conversation list and detail`() = runBlocking {
        server.enqueue(
            json(
                """{"items":[{"id":2,"title":"B","updatedAt":"2026-12-14T10:00:00.000Z"},{"id":1,"title":"A","updatedAt":"2026-12-13T10:00:00.000Z"}]}""",
            ),
        )
        val list = api.conversations()
        assertEquals(listOf(2L, 1L), list.items.map { it.id })
        assertEquals("/api/admin/assistant/conversations", server.takeRequest().url.encodedPath)

        server.enqueue(
            json(
                """{"id":2,"title":"B","updatedAt":"2026-12-14T10:00:00.000Z","messages":[
                    {"role":"user","content":"Bills?","context":{"threadId":"t-1","subject":"Invoice"}},
                    {"role":"assistant","content":"Two [#5].","steps":[{"id":"s1","label":"Search mail","status":"ok","summary":"Found 2"},
                      {"id":"s2","label":"Draft","status":"error","summary":"已停止","draftId":4}],
                      "model":"m","channelName":null,"usage":{"inputTokens":1,"outputTokens":2,"cacheReadTokens":0,"cost":0.5,"durationMs":9,"rounds":1}},
                    {"role":"assistant","content":"","error":"AI is not enabled"},
                    {"role":"robot","content":"unknown role falls back"}]}""",
            ),
        )
        val c = api.conversation(2)
        assertEquals("/api/admin/assistant/conversations/2", server.takeRequest().url.encodedPath)
        assertEquals(AssistantRole.User, c.messages[0].role)
        assertEquals("t-1", c.messages[0].context?.threadId)
        assertEquals(AssistantStepStatus.Error, c.messages[1].steps[1].status)
        assertEquals(4L, c.messages[1].steps[1].draftId)
        assertEquals(0.5, c.messages[1].usage?.cost!!, 0.0)
        assertEquals("AI is not enabled", c.messages[2].error)
        assertEquals(AssistantRole.Assistant, c.messages[3].role)
    }

    @Test
    fun `rename sends a patch with the title`() = runBlocking {
        server.enqueue(json("""{"id":3,"title":"New"}"""))
        val r = api.rename(3, AssistantRenameRequest("New"))
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/api/admin/assistant/conversations/3", req.url.encodedPath)
        assertEquals("""{"title":"New"}""", req.body!!.utf8())
        assertEquals("New", r.title)
    }

    @Test
    fun `delete tolerates the ok body`() = runBlocking {
        server.enqueue(json("""{"ok":true}"""))
        api.delete(3)
        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertEquals("/api/admin/assistant/conversations/3", req.url.encodedPath)
    }

    @Test
    fun `cited message resolves to its thread`() = runBlocking {
        server.enqueue(
            json(
                """{"id":55,"threadId":"th-9","subject":"Invoice","from":{"name":"Shop","address":"shop@example.com"},"date":"2026-12-01T00:00:00Z","text":"..."}""",
            ),
        )
        val ref = api.message(55)
        val req = server.takeRequest()
        assertEquals("/api/v1/messages/55", req.url.encodedPath)
        assertEquals("text", req.url.queryParameter("format"))
        assertEquals("th-9", ref.threadId)
        assertEquals("Shop", ref.from.name)
    }
}

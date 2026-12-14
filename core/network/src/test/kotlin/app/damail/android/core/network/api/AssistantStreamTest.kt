package app.damail.android.core.network.api

import app.damail.android.core.model.AssistantChatContext
import app.damail.android.core.model.AssistantChatRequest
import app.damail.android.core.model.AssistantEffort
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantUsage
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class AssistantStreamTest {
    private lateinit var server: MockWebServer
    private lateinit var stream: AssistantStream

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
                    chain.proceed(
                        r.newBuilder().url(r.url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()).build(),
                    )
                }.build()
        stream = AssistantStream(client, DamailJson)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun sse(vararg events: String) = events.joinToString("") { "data: $it\n\n" }

    private fun enqueueStream(body: String, throttle: Boolean = false) {
        val b = MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream").body(body)
        if (throttle) b.throttleBody(9, 2, TimeUnit.MILLISECONDS)
        server.enqueue(b.build())
    }

    private fun collect(request: AssistantChatRequest = AssistantChatRequest(content = "hi")) = runBlocking {
        withTimeout(10_000) { stream.chat(request).toList() }
    }

    @Test
    fun `every event type of the server is decoded in order`() {
        enqueueStream(
            sse(
                """{"type":"conversation","id":7,"title":"hi"}""",
                """{"type":"title","id":7,"title":"Greeting"}""",
                """{"type":"model","model":"m1","channelName":"Main"}""",
                """{"type":"thinking","delta":"hmm"}""",
                """{"type":"text","delta":"Hello\n"}""",
                """{"type":"tool","id":"t1","name":"search_emails","label":"Search mail: bills"}""",
                """{"type":"tool_done","id":"t1","ok":true,"summary":"Found 3"}""",
                """{"type":"tool","id":"t2","name":"draft_email","label":"Draft reply"}""",
                """{"type":"tool_done","id":"t2","ok":false,"summary":"No recipient","draftId":12}""",
                """{"type":"usage","inputTokens":100,"outputTokens":20,"cacheReadTokens":5,"cost":null,"durationMs":1500,"rounds":2,"genMs":900,"ttftMs":300}""",
                """{"type":"error","message":"AI API error 500"}""",
                """{"type":"done"}""",
            ),
        )
        val events = collect()
        assertEquals(
            listOf(
                AssistantEvent.Conversation(7, "hi"),
                AssistantEvent.Title(7, "Greeting"),
                AssistantEvent.Model("m1", "Main"),
                AssistantEvent.Thinking("hmm"),
                AssistantEvent.Text("Hello\n"),
                AssistantEvent.ToolStart("t1", "search_emails", "Search mail: bills"),
                AssistantEvent.ToolDone("t1", ok = true, summary = "Found 3", draftId = null),
                AssistantEvent.ToolStart("t2", "draft_email", "Draft reply"),
                AssistantEvent.ToolDone("t2", ok = false, summary = "No recipient", draftId = 12),
                AssistantEvent.Usage(AssistantUsage(100, 20, 5, null, 1500, 2, 900, 300)),
                AssistantEvent.Error("AI API error 500"),
                AssistantEvent.Done,
            ),
            events,
        )
    }

    @Test
    fun `a stream recorded from a real server decodes, including the missing done event`() {
        // Captured from a test instance backed by a stub model (synthetic text). Note the order (title before the
        // first tool call), the "\n\n" the server inserts between tool rounds, and that no `done` arrives.
        enqueueStream(
            sse(
                """{"type":"conversation","id":3,"title":"What is new?"}""",
                """{"type":"model","model":"stub-model-2","channelName":"Stub"}""",
                """{"type":"title","id":3,"title":"Stub chat"}""",
                """{"type":"text","delta":"Let me"}""",
                """{"type":"text","delta":" look. "}""",
                """{"type":"tool","id":"call_1","name":"search_emails","label":"搜索邮件：is:unread"}""",
                """{"type":"tool_done","id":"call_1","ok":true,"summary":"找到 3+ 封"}""",
                """{"type":"text","delta":"\n\n"}""",
                """{"type":"text","delta":"You have a **new message** [#38]."}""",
                """{"type":"usage","inputTokens":120,"outputTokens":52,"cacheReadTokens":0,"cost":null,"durationMs":3099,"rounds":2,"genMs":3073,"ttftMs":17}""",
            ),
        )
        val events = collect()
        assertEquals(
            listOf(
                "Conversation", "Model", "Title", "Text", "Text", "ToolStart", "ToolDone", "Text", "Text", "Usage",
            ),
            events.map { it::class.simpleName },
        )
        assertEquals(
            "Let me look. \n\nYou have a **new message** [#38].",
            events.filterIsInstance<AssistantEvent.Text>().joinToString("") { it.delta },
        )
        assertEquals(AssistantEvent.ToolDone("call_1", true, "找到 3+ 封", null), events[6])
    }

    @Test
    fun `request is a json POST that omits unset fields`() {
        enqueueStream(sse("""{"type":"done"}"""))
        collect(
            AssistantChatRequest(
                content = "Summarize",
                conversationId = 3,
                channelId = "ch1",
                model = "m1",
                effort = AssistantEffort.XHigh,
                context = AssistantChatContext("thread-1"),
            ),
        )
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/admin/assistant/chat", recorded.url.encodedPath)
        assertEquals("text/event-stream", recorded.headers["Accept"])
        assertTrue(recorded.headers["Content-Type"]!!.startsWith("application/json"))
        assertEquals(
            """{"content":"Summarize","conversationId":3,"channelId":"ch1","model":"m1","effort":"xhigh","context":{"threadId":"thread-1"}}""",
            recorded.body!!.utf8(),
        )
    }

    @Test
    fun `minimal request carries only the content`() {
        enqueueStream(sse("""{"type":"done"}"""))
        collect(AssistantChatRequest(content = "hi"))
        assertEquals("""{"content":"hi"}""", server.takeRequest().body!!.utf8())
    }

    @Test
    fun `events split across network chunks are reassembled`() {
        enqueueStream(
            sse(
                """{"type":"conversation","id":1,"title":"t"}""",
                """{"type":"text","delta":"first chunk of a longer line"}""",
                """{"type":"text","delta":"second"}""",
                """{"type":"done"}""",
            ),
            throttle = true,
        )
        assertEquals(
            listOf(
                AssistantEvent.Conversation(1, "t"),
                AssistantEvent.Text("first chunk of a longer line"),
                AssistantEvent.Text("second"),
                AssistantEvent.Done,
            ),
            collect(),
        )
    }

    @Test
    fun `unknown events, malformed json, comments and events without required fields are skipped`() {
        enqueueStream(
            ": keep-alive\n\n" +
                sse(
                    """{"type":"hologram","x":1}""",
                    "not json at all",
                    "[1,2,3]",
                    """{"type":"conversation"}""",
                    """{"type":"text","delta":"kept"}""",
                    """{"type":"tool_done","ok":true}""",
                ),
        )
        assertEquals(listOf<AssistantEvent>(AssistantEvent.Text("kept")), collect())
    }

    @Test
    fun `text deltas keep newlines and unicode`() {
        enqueueStream(sse("""{"type":"text","delta":"行一\n\n- item \"quoted\""}"""))
        assertEquals(listOf<AssistantEvent>(AssistantEvent.Text("行一\n\n- item \"quoted\"")), collect())
    }

    @Test
    fun `stream that ends without done completes normally`() {
        enqueueStream(sse("""{"type":"conversation","id":1,"title":"t"}""", """{"type":"error","message":"AI is not enabled"}"""))
        assertEquals(listOf(AssistantEvent.Conversation(1, "t"), AssistantEvent.Error("AI is not enabled")), collect())
    }

    @Test
    fun `rejected request fails with the localized server error`() {
        server.enqueue(
            MockResponse.Builder().code(
                400,
            ).addHeader("Content-Type", "application/json").body("""{"error":"Message cannot be empty"}""").build(),
        )
        val e = failure()
        assertTrue(e is DamailException.Http)
        assertEquals(400, (e as DamailException.Http).status)
        assertEquals("Message cannot be empty", e.message)
    }

    @Test
    fun `unauthorized keeps the server text`() {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"Sign in first"}""").build())
        val e = failure()
        assertTrue(e is DamailException.Unauthorized)
        assertEquals("Sign in first", e.message)
    }

    @Test
    fun `busy queue is an http failure with the retry hint text`() {
        server.enqueue(
            MockResponse
                .Builder()
                .code(503)
                .addHeader("Retry-After", "30")
                .body("""{"error":"Too many AI requests are queued; try again later"}""")
                .build(),
        )
        val e = failure() as DamailException.Http
        assertEquals(503, e.status)
        assertEquals("Too many AI requests are queued; try again later", e.message)
    }

    @Test
    fun `error body that is not json leaves the message empty`() {
        server.enqueue(MockResponse.Builder().code(502).body("<html>Bad gateway</html>").build())
        val e = failure() as DamailException.Http
        assertEquals(502, e.status)
        assertNull(e.message)
    }

    @Test
    fun `a response that is not an event stream is a protocol failure`() {
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "text/html").body("<html></html>").build())
        assertTrue(failure() is DamailException.Protocol)
    }

    @Test
    fun `connection that cannot be opened is a network failure`() {
        server.close()
        assertTrue(failure() is DamailException.Network)
    }

    @Test
    fun `collector stopping early does not hang on an open stream`() {
        // Header + first event arrive, then the body trickles so slowly that only cancellation can end it.
        val b = MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream")
        b.body(sse("""{"type":"conversation","id":9,"title":"t"}""") + ": " + "x".repeat(2_000) + "\n\n")
        b.throttleBody(60, 1_000, TimeUnit.MILLISECONDS)
        server.enqueue(b.build())
        val first = runBlocking { withTimeout(5_000) { stream.chat(AssistantChatRequest(content = "hi")).first() } }
        assertEquals(AssistantEvent.Conversation(9, "t"), first)
    }

    private fun failure(): Throwable {
        try {
            collect()
        } catch (e: Throwable) {
            return e
        }
        fail("expected the stream to fail")
        throw AssertionError()
    }
}

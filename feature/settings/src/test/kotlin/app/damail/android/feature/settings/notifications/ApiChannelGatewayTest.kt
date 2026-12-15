package app.damail.android.feature.settings.notifications

import app.damail.android.core.model.WebPushConfig
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.ChannelsApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ApiChannelGatewayTest {
    private lateinit var server: MockWebServer
    private lateinit var gateway: ApiChannelGateway
    private val config = WebPushConfig("https://push.example.com/up/one", "P", "A")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val api =
            Retrofit
                .Builder()
                .baseUrl(server.url("/"))
                .client(OkHttpClient())
                .addConverterFactory(DamailJson.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ChannelsApi::class.java)
        gateway = ApiChannelGateway(api)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun reply(code: Int, body: String, type: String = "application/json") =
        MockResponse.Builder().code(code).addHeader("Content-Type", type).body(body).build()

    private fun list(types: String, ids: String = "") = """{"items":[$ids],"events":["message.received","test"],"types":$types}"""

    @Test
    fun `a server that lists webpush and answers the key supports Web Push`() = runBlocking {
        server.enqueue(reply(200, list("""["webhook","webpush"]""", """{"id":3,"type":"webhook"},{"id":7,"type":"webpush"}""")))
        server.enqueue(reply(200, """{"publicKey":"BKEY"}"""))
        val probe = gateway.probe()
        assertEquals(ServerChannels(ServerSupport.Supported("BKEY"), setOf(3L, 7L)), probe)
        // One list request, then the key; nothing else.
        assertEquals(
            listOf("/api/admin/channels", "/api/admin/channels/webpush/vapid"),
            (1..server.requestCount).map {
                server.takeRequest().url.encodedPath
            },
        )
    }

    @Test
    fun `a server without webpush in its types is unsupported and the VAPID route is never requested`() = runBlocking {
        server.enqueue(reply(200, list("""["webhook","feishu"]""", """{"id":3,"type":"webhook"}""")))
        assertEquals(ServerChannels(ServerSupport.Unsupported, setOf(3L)), gateway.probe())
        assertEquals(1, server.requestCount)
        assertEquals("/api/admin/channels", server.takeRequest().url.encodedPath)

        // An older answer without `types` at all says the same.
        server.enqueue(reply(200, """{"items":[],"events":[]}"""))
        assertEquals(ServerSupport.Unsupported, gateway.probe().support)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a list that cannot be read leaves the support unknown and asks for nothing more`() = runBlocking {
        val unknown = ServerChannels(ServerSupport.Unknown, null)
        server.enqueue(reply(500, """{"error":"boom"}"""))
        assertEquals(unknown, gateway.probe())
        server.enqueue(reply(401, """{"error":"unauthorized"}"""))
        assertEquals(unknown, gateway.probe())
        server.enqueue(reply(404, "404 Not Found", "text/plain"))
        assertEquals(unknown, gateway.probe())
        server.enqueue(reply(200, "<html><body>Sign in</body></html>", "text/html"))
        assertEquals(unknown, gateway.probe())
        assertEquals(4, server.requestCount) // the VAPID route was never requested
    }

    @Test
    fun `no connection leaves the support unknown`() = runBlocking {
        val api =
            Retrofit
                .Builder()
                .baseUrl("http://127.0.0.1:1/") // nothing listens there: connection refused
                .client(OkHttpClient())
                .addConverterFactory(DamailJson.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ChannelsApi::class.java)
        assertEquals(ServerChannels(ServerSupport.Unknown, null), ApiChannelGateway(api).probe())
    }

    @Test
    fun `the key request of a server that lists webpush can still fail in three ways`() = runBlocking {
        val webpush = list("""["webpush"]""", """{"id":7}""")
        server.enqueue(reply(200, webpush))
        server.enqueue(reply(404, """{"error":"not found"}"""))
        assertEquals(ServerChannels(ServerSupport.Unsupported, setOf(7L)), gateway.probe())

        server.enqueue(reply(200, webpush))
        server.enqueue(reply(500, """{"error":"boom"}"""))
        assertEquals(ServerChannels(ServerSupport.Unknown, setOf(7L)), gateway.probe())

        // Not JSON where the key should be: not a server with Web Push (no gate in this plain client).
        server.enqueue(reply(200, webpush))
        server.enqueue(reply(200, "<html><body>Sign in</body></html>", "text/html"))
        assertEquals(ServerChannels(ServerSupport.Unsupported, setOf(7L)), gateway.probe())
    }

    @Test
    fun `create asks for new mail only and returns the id`() = runBlocking {
        server.enqueue(reply(201, """{"id":12,"name":"n","type":"webpush","events":["message.received"],"enabled":true}"""))
        assertEquals(12L, gateway.create("DaMail Android · Pixel", config))
        val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals(listOf("message.received"), sent["events"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("DaMail Android · Pixel", sent["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `update says false for a channel that is gone and fails on other errors`() = runBlocking {
        server.enqueue(reply(200, """{"id":12,"name":"n","type":"webpush","events":[],"enabled":true}"""))
        assertTrue(gateway.update(12, config))
        server.enqueue(reply(404, """{"error":"not found"}"""))
        assertFalse(gateway.update(12, config))
        server.enqueue(reply(400, """{"error":"bad endpoint"}"""))
        val e = assertThrows(DamailException.Http::class.java) { runBlocking { gateway.update(12, config) } }
        assertEquals(400, e.status)
    }

    @Test
    fun `delete sends the id`() = runBlocking {
        server.enqueue(reply(200, """{"ok":true}"""))
        gateway.delete(12)
        assertEquals("/api/admin/channels/12", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a changed endpoint patches the config and nothing the user set in the web`() = runBlocking {
        server.enqueue(reply(200, """{"id":12,"name":"n","type":"webpush","events":["message.received","test"],"enabled":false}"""))
        gateway.update(12, config)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        // No events, no enabled, no name: they would overwrite what the user chose in the web UI.
        assertEquals(setOf("config"), Json.parseToJsonElement(request.body!!.utf8()).jsonObject.keys)
    }
}

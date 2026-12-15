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

    @Test
    fun `a 200 with a key means the server supports Web Push`() = runBlocking {
        server.enqueue(reply(200, """{"publicKey":"BKEY"}"""))
        assertEquals(ServerSupport.Supported("BKEY"), gateway.support())
    }

    @Test
    fun `a 404 means an older server`() = runBlocking {
        server.enqueue(reply(404, """{"error":"not found"}"""))
        assertEquals(ServerSupport.Unsupported, gateway.support())
        server.enqueue(reply(404, "404 Not Found", "text/plain"))
        assertEquals(ServerSupport.Unsupported, gateway.support())
    }

    @Test
    fun `an HTML page where JSON should be is not a server with Web Push`() = runBlocking {
        server.enqueue(reply(200, "<html><body>Sign in</body></html>", "text/html"))
        assertEquals(ServerSupport.Unsupported, gateway.support())
    }

    @Test
    fun `trouble leaves the support unknown`() = runBlocking {
        server.enqueue(reply(500, """{"error":"boom"}"""))
        assertEquals(ServerSupport.Unknown, gateway.support())
        server.enqueue(reply(401, """{"error":"unauthorized"}"""))
        assertEquals(ServerSupport.Unknown, gateway.support())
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
        assertEquals(ServerSupport.Unknown, ApiChannelGateway(api).support())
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
}

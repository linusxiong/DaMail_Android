package app.damail.android.core.network.api

import app.damail.android.core.model.ChannelPatch
import app.damail.android.core.model.ChannelRef
import app.damail.android.core.model.WebPushChannelRequest
import app.damail.android.core.model.WebPushConfig
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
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

class ChannelsApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ChannelsApi

    private val config = WebPushConfig("https://push.example.com/up/abc123", "BPublicKey_-", "authSecret_-")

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
                .create(ChannelsApi::class.java)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun body(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    @Test
    fun `vapid reads the public key from the webpush path`() = runBlocking {
        server.enqueue(json("""{"publicKey":"BKey123"}"""))
        assertEquals("BKey123", api.vapid().publicKey)
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/admin/channels/webpush/vapid", req.url.encodedPath)
    }

    @Test
    fun `a server without the feature answers 404, which maps to an Http error`() = runBlocking {
        server.enqueue(json("""{"error":"not found"}""", 404))
        val e = assertThrows(DamailException.Http::class.java) { runBlocking { apiCall { api.vapid() } } }
        assertEquals(404, e.status)
    }

    @Test
    fun `create posts the webpush channel with its keys, events and enabled flag`() = runBlocking {
        server.enqueue(
            json(
                """{"id":7,"name":"DaMail Android · Pixel","type":"webpush","events":["message.received"],"enabled":true,"createdAt":"x","config":{"endpoint":"https://m"}}""",
            ),
        )
        val channel = api.create(WebPushChannelRequest("DaMail Android · Pixel", config, listOf("message.received")))
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/admin/channels", req.url.encodedPath)
        val sent = body(req.body!!.utf8())
        assertEquals("webpush", sent["type"]!!.jsonPrimitive.content)
        assertEquals("DaMail Android · Pixel", sent["name"]!!.jsonPrimitive.content)
        assertTrue(sent["enabled"]!!.jsonPrimitive.boolean)
        assertEquals(listOf("message.received"), sent["events"]!!.jsonArray.map { it.jsonPrimitive.content })
        val cfg = sent["config"]!!.jsonObject
        assertEquals(setOf("endpoint", "p256dh", "auth"), cfg.keys)
        assertEquals("https://push.example.com/up/abc123", cfg["endpoint"]!!.jsonPrimitive.content)
        assertEquals("BPublicKey_-", cfg["p256dh"]!!.jsonPrimitive.content)
        assertEquals("authSecret_-", cfg["auth"]!!.jsonPrimitive.content)
        assertEquals(7L, channel.id)
        assertEquals("webpush", channel.type)
    }

    @Test
    fun `list reads only the ids and ignores everything else the server sends`() = runBlocking {
        server.enqueue(
            json(
                """{"items":[{"id":3,"name":"Slack","type":"webhook","events":["test"],"enabled":true,"config":{"url":"https://m"}},
                    {"id":7,"name":"n","type":"webpush","events":[],"enabled":false,"createdAt":"x","extra":{"a":1}}],
                    "events":["message.received","test"],"types":["webhook","webpush"]}""",
            ),
        )
        val list = api.list()
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/admin/channels", req.url.encodedPath)
        assertEquals(listOf(ChannelRef(3), ChannelRef(7)), list.items)
        assertEquals(listOf("webhook", "webpush"), list.types)
    }

    @Test
    fun `list tolerates an empty answer`() = runBlocking {
        server.enqueue(json("""{"events":[],"types":[]}"""))
        val list = api.list()
        assertEquals(emptyList<ChannelRef>(), list.items)
        assertEquals(emptyList<String>(), list.types) // an older answer without `types`: no Web Push
    }

    @Test
    fun `update patches only the config`() = runBlocking {
        server.enqueue(json("""{"id":7,"name":"n","type":"webpush","events":[],"enabled":false}"""))
        val channel = api.update(7, ChannelPatch(config = config))
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/api/admin/channels/7", req.url.encodedPath)
        val sent = body(req.body!!.utf8())
        assertEquals(setOf("config"), sent.keys)
        assertFalse(channel.enabled)
    }

    @Test
    fun `update of a channel that is gone is a 404`() = runBlocking {
        server.enqueue(json("""{"error":"not found"}""", 404))
        val e = assertThrows(DamailException.Http::class.java) { runBlocking { apiCall { api.update(9, ChannelPatch(config = config)) } } }
        assertEquals(404, e.status)
    }

    @Test
    fun `delete tolerates the ok body and an empty one`() = runBlocking {
        server.enqueue(json("""{"ok":true}"""))
        api.delete(7)
        server.enqueue(MockResponse.Builder().code(200).build())
        api.delete(8)
        val first = server.takeRequest()
        assertEquals("DELETE", first.method)
        assertEquals("/api/admin/channels/7", first.url.encodedPath)
        assertEquals("/api/admin/channels/8", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `the config never prints its secrets`() {
        assertFalse(config.toString().contains("abc123"))
        assertFalse(config.toString().contains("authSecret"))
    }
}

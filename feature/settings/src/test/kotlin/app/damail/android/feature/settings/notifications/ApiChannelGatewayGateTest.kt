package app.damail.android.feature.settings.notifications

import app.damail.android.core.network.CookiePersistence
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.ServerUrlSource
import app.damail.android.core.network.SessionCookieJar
import app.damail.android.core.network.api.AssistantApi
import app.damail.android.core.network.api.ChannelsApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Cookie
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The real network stack, with a server like the official image: a route it does not have is not a 404 but its web page
 * (200 text/html). The stack takes such an answer for an access gate and the app would ask for access, so the app must
 * never request a route that may not exist.
 */
class ApiChannelGatewayGateTest {
    private lateinit var server: MockWebServer
    private lateinit var network: DamailNetwork
    private lateinit var gateway: ApiChannelGateway
    private val requests = CopyOnWriteArrayList<String>()

    /** What `GET /api/admin/channels` answers; every other path gets the web page. */
    private var channelsAnswer = """{"items":[{"id":3,"type":"webhook"}],"events":["test"],"types":["webhook","feishu"]}"""
    private var vapidAnswer: MockResponse? = null

    private fun json(body: String) = MockResponse.Builder().code(200).addHeader("content-type", "application/json").body(body).build()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += "${request.method} ${request.url.encodedPath}"
                    return when (request.url.encodedPath) {
                        "/api/admin/channels" -> json(channelsAnswer)
                        "/api/admin/channels/webpush/vapid" -> vapidAnswer ?: spaFallback()
                        else -> spaFallback()
                    }
                }
            }
        server.start()
        network =
            DamailNetwork(
                serverUrl = ServerUrlSource { server.url("/") },
                cookieJar =
                SessionCookieJar(
                    object : CookiePersistence {
                        override fun load(): List<Cookie> = emptyList()

                        override fun save(cookies: List<Cookie>) = Unit
                    },
                ),
                locale = { "en" },
                userAgent = "test",
            )
        gateway = ApiChannelGateway(network.service<ChannelsApi>())
    }

    @After
    fun tearDown() {
        server.close()
        network.client.dispatcher.executorService.shutdown()
        network.client.connectionPool.evictAll()
    }

    private fun spaFallback() = MockResponse.Builder().code(
        200,
    ).addHeader("content-type", "text/html; charset=utf-8").body("<!doctype html><html><body>DaMail</body></html>").build()

    @Test
    fun `an old server is found out from its list, without a gate report and without touching the VAPID route`() = runBlocking {
        val probe = gateway.probe()
        assertEquals(ServerSupport.Unsupported, probe.support)
        assertEquals(setOf(3L), probe.channelIds)
        assertEquals(listOf("GET /api/admin/channels"), requests.toList())
        assertNull("the app must not ask for access", network.accessGate.challenge.value)
    }

    @Test
    fun `a server with Web Push is supported and not reported as a gate either`() = runBlocking {
        channelsAnswer = """{"items":[{"id":7,"type":"webpush"}],"events":["test"],"types":["webhook","webpush"]}"""
        vapidAnswer = json("""{"publicKey":"BKEY"}""")
        val probe = gateway.probe()
        assertEquals(ServerSupport.Supported("BKEY"), probe.support)
        assertEquals(setOf(7L), probe.channelIds)
        assertEquals(listOf("GET /api/admin/channels", "GET /api/admin/channels/webpush/vapid"), requests.toList())
        assertNull(network.accessGate.challenge.value)
    }

    @Test
    fun `a server that lists webpush but has no VAPID route is unsupported, not a gate`() = runBlocking {
        // The API changed (for example in review upstream): the list says webpush, the key route is the web page.
        channelsAnswer = """{"items":[{"id":7,"type":"webpush"}],"events":["test"],"types":["webhook","webpush"]}"""
        val probe = gateway.probe()
        assertEquals(ServerSupport.Unsupported, probe.support)
        assertEquals(listOf("GET /api/admin/channels", "GET /api/admin/channels/webpush/vapid"), requests.toList())
        assertNull("the app must not ask for access", network.accessGate.challenge.value)
    }

    @Test
    fun `any other unknown API route still reads as a gate, which is why only the list is used to find out`() = runBlocking {
        assertThrows(DamailException.Gated::class.java) { runBlocking { apiCall { network.service<AssistantApi>().models() } } }
        assertNotNull(network.accessGate.challenge.value)
    }
}

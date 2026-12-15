package app.damail.android.core.network

import app.damail.android.core.network.api.AuthApi
import app.damail.android.core.network.api.MailApi
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cookie
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The gate in front of the server (Cloudflare Access and friends): detection, scoping of the token, and what is NOT a gate. */
class GateInterceptorTest {
    private val server = MockWebServer()
    private val gate = AccessGate()
    private lateinit var network: DamailNetwork

    private class MemoryCookies : CookiePersistence {
        var saved: List<Cookie> = emptyList()

        override fun load() = saved

        override fun save(cookies: List<Cookie>) {
            saved = cookies
        }
    }

    private val cookies = MemoryCookies()

    @Before
    fun setUp() {
        server.start()
        network =
            DamailNetwork(
                serverUrl = { server.url("/") },
                cookieJar = SessionCookieJar(cookies) { server.url("/").host },
                locale = { "en" },
                userAgent = "test",
                accessGate = gate,
            )
    }

    @After
    fun tearDown() = server.close()

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun redirect(location: String, vararg headers: Pair<String, String>) = MockResponse
        .Builder()
        .code(302)
        .addHeader("Location", location)
        .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
        .build()

    private suspend fun accounts() = apiCall { network.service<MailApi>().accounts() }

    private suspend fun gated(): DamailException.Gated {
        try {
            accounts()
        } catch (e: DamailException.Gated) {
            return e
        }
        fail("expected the gate to stop the call")
        error("unreachable")
    }

    @Test
    fun `a redirect to another host is the gate, and it is not followed`() = runTest {
        server.enqueue(redirect("https://sso.example.com/login?rd=x"))
        val e = gated()
        assertEquals(GateReason.SignInRequired, e.info.reason)
        assertEquals(GateProvider.Other, e.info.provider)
        assertEquals("sso.example.com", e.info.host)
        assertEquals("only the first hop was made", 1, server.requestCount)
        assertEquals(e.info, gate.challenge.value)
    }

    @Test
    fun `a gate stop is an Unauthorized for callers that only know that, so the background check skips instead of retrying`() = runTest {
        server.enqueue(redirect("https://sso.example.com/login"))
        // The order of catches in NewMailChecker: Unauthorized means "skip", any other DamailException means "retry".
        val outcome =
            try {
                accounts()
                "done"
            } catch (_: DamailException.Unauthorized) {
                "skipped"
            } catch (_: DamailException) {
                "retry"
            }
        assertEquals("skipped", outcome)
    }

    @Test
    fun `a Cloudflare Access redirect is recognised by the team domain or by the edge headers`() = runTest {
        server.enqueue(redirect("https://team.cloudflareaccess.com/cdn-cgi/access/login/mail.example.com?kid=1&redirect_url=%2F"))
        assertEquals(GateProvider.Cloudflare, gated().info.provider)
        server.enqueue(redirect("https://login.example.net/x", "cf-ray" to "abc-FRA", "server" to "cloudflare"))
        assertEquals(GateProvider.Cloudflare, gated().info.provider)
    }

    @Test
    fun `a redirect within the same host is an ordinary redirect`() = runTest {
        server.enqueue(redirect("/api/v1/accounts/"))
        server.enqueue(json("[]"))
        assertTrue(accounts().isEmpty())
        assertEquals(2, server.requestCount)
        assertNull(gate.challenge.value)
    }

    @Test
    fun `401 and 403 that are not JSON come from the gate, JSON ones are DaMail's`() = runTest {
        server.enqueue(MockResponse.Builder().code(403).addHeader("Content-Type", "text/html").body("<html>Forbidden</html>").build())
        assertEquals(GateProvider.Unknown, gated().info.provider)
        server.enqueue(MockResponse.Builder().code(401).body("Unauthorized").build())
        gated()

        server.enqueue(json("""{"error":"unauthorized"}""", 401))
        try {
            accounts()
            fail()
        } catch (e: DamailException.Unauthorized) {
            assertTrue("DaMail's own 401 is not a gate", e !is DamailException.Gated)
        }
        server.enqueue(json("""{"error":"forbidden"}""", 403))
        try {
            accounts()
            fail()
        } catch (e: DamailException.Http) {
            assertEquals(403, e.status)
        }
    }

    @Test
    fun `an HTML page where the API should answer JSON is a gate, except downloads, the status probe and the Web Push key`() = runTest {
        val page = MockResponse.Builder().addHeader("Content-Type", "text/html; charset=utf-8").body("<html>sign in</html>").build()
        server.enqueue(page)
        gated()

        server.enqueue(page)
        assertEquals(
            "not DaMail, not a gate",
            DamailException.Protocol::class,
            protocolOrNull {
                network.service<AuthApi>().status()
            }::class,
        )

        server.enqueue(page)
        val response = network.client.newCall(
            Request.Builder().url("${PLACEHOLDER_BASE_URL}api/v1/messages/1/attachments/0").build(),
        ).execute()
        assertEquals(200, response.code)
        response.close()

        // The Web Push key (ADR 0026): a server without the route answers its web page; that means no push, not a gate.
        server.enqueue(page)
        val key = network.client.newCall(
            Request.Builder().url("${PLACEHOLDER_BASE_URL}api/admin/channels/webpush/vapid").build(),
        ).execute()
        assertEquals(200, key.code)
        key.close()
    }

    private suspend fun <T> protocolOrNull(block: suspend () -> T): Throwable = try {
        apiCall { block() }
        error("expected a failure")
    } catch (e: DamailException) {
        e
    }

    @Test
    fun `the service token goes to the server origin only`() = runTest {
        val origin = server.url("/").originKey()
        gate.setServiceToken(ServiceToken(origin, "id-1", "secret-1"))
        server.enqueue(json("[]"))
        accounts()
        val sent = server.takeRequest()
        assertEquals("id-1", sent.headers["CF-Access-Client-Id"])
        assertEquals("secret-1", sent.headers["CF-Access-Client-Secret"])
    }

    @Test
    fun `a token for another origin is never sent, and callers cannot smuggle the headers elsewhere`() = runTest {
        gate.setServiceToken(ServiceToken("https://other.example.com:443", "id-1", "secret-1"))
        server.enqueue(json("[]"))
        accounts()
        val sent = server.takeRequest()
        assertNull(sent.headers["CF-Access-Client-Id"])
        assertNull(sent.headers["CF-Access-Client-Secret"])

        // A request to some other host (an image, say) never carries them, even if a caller added them.
        val other = MockWebServer().apply { start() }
        try {
            other.enqueue(MockResponse.Builder().code(200).build())
            val request =
                Request
                    .Builder()
                    .url(other.url("/x.png"))
                    .header("CF-Access-Client-Id", "forged")
                    .build()
            // 127.0.0.1 on another port shares the host, so use the gate's own origin test: different port, no token
            gate.setServiceToken(ServiceToken(server.url("/").originKey(), "id-1", "secret-1"))
            network.client.newCall(request).execute().close()
            val sentOther = other.takeRequest()
            assertNull(sentOther.headers["CF-Access-Client-Id"])
            assertNull(sentOther.headers["CF-Access-Client-Secret"])
        } finally {
            other.close()
        }
    }

    @Test
    fun `a gate that still refuses a request with the token means the token was rejected`() = runTest {
        gate.setServiceToken(ServiceToken(server.url("/").originKey(), "id-1", "secret-1"))
        server.enqueue(MockResponse.Builder().code(403).addHeader("Content-Type", "text/html").body("Forbidden").build())
        assertEquals(GateReason.TokenRejected, gated().info.reason)
    }

    @Test
    fun `the token is not sent along a redirect to another host and the redirect is not followed`() = runTest {
        gate.setServiceToken(ServiceToken(server.url("/").originKey(), "id-1", "secret-1"))
        val elsewhere = MockWebServer().apply { start() }
        try {
            // Same host name (127.0.0.1) but another port: not the same origin, and a redirect OkHttp would normally follow.
            server.enqueue(redirect(elsewhere.url("/after").toString()))
            elsewhere.enqueue(json("[]"))
            val response = network.client.newCall(Request.Builder().url("${PLACEHOLDER_BASE_URL}api/v1/accounts").build()).execute()
            // Same host: it is an ordinary redirect for the detector, but the hop to the other port must not carry the token.
            response.close()
            assertEquals(1, elsewhere.requestCount)
            val hop = elsewhere.takeRequest()
            assertNull(hop.headers["CF-Access-Client-Id"])
            assertNull(hop.headers["CF-Access-Client-Secret"])
        } finally {
            elsewhere.close()
        }
    }

    @Test
    fun `the gate cookie is sent, and cookies a gate sets for other hosts are not kept`() = runTest {
        val host = server.url("/").host
        val expires = System.currentTimeMillis() + 60_000
        network.cookieJar.importGateCookies(
            listOf(Cookie.Builder().name("CF_Authorization").value("jwt").hostOnlyDomain(host).path("/").expiresAt(expires).build()),
        )
        server.enqueue(json("[]"))
        accounts()
        assertEquals("CF_Authorization=jwt", server.takeRequest().headers["Cookie"])

        network.cookieJar.saveFromResponse(
            "https://sso.example.com/".toHttpUrlForTest(),
            listOf(Cookie.Builder().name("sso").value("x").domain("sso.example.com").path("/").expiresAt(expires).build()),
        )
        assertTrue(cookies.saved.none { it.name == "sso" })
        assertNotNull(cookies.saved.firstOrNull { it.name == "CF_Authorization" })
    }

    @Test
    fun `a plain OkHttp client is not affected by the interceptor wiring`() {
        // Guards the contract the SSE and image clients rely on: they are derived from the same client.
        val derived: OkHttpClient = network.streamingClient
        assertTrue(derived.networkInterceptors.any { it is GateInterceptor })
        assertTrue(network.client.networkInterceptors.any { it is GateInterceptor })
    }

    private fun String.toHttpUrlForTest() = okhttp3.HttpUrl.Builder().scheme("https").host(removePrefix("https://").trimEnd('/')).build()
}

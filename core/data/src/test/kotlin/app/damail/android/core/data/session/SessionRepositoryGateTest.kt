package app.damail.android.core.data.session

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.network.AccessGate
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.GateProvider
import app.damail.android.core.network.GateReason
import app.damail.android.core.network.SessionCookieJar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The setup steps in front of the account sign-in, against a MockWebServer standing in for a gated DaMail server. */
class SessionRepositoryGateTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private lateinit var store: SessionStore
    private lateinit var network: DamailNetwork
    private lateinit var repo: SessionRepository

    @Before
    fun setUp() {
        server.start()
        store = SessionStore(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "session.preferences_pb") }, scope)
        val serverUrl = { repo.current() }
        network =
            DamailNetwork(
                serverUrl = { serverUrl() },
                cookieJar = SessionCookieJar(store) { repo.current()?.host },
                locale = { "en" },
                userAgent = "test",
                accessGate = AccessGate(store),
            )
        repo = SessionRepository(store, { network }, { JsonCache(MemoryDao(), DamailJson) }, scope)
    }

    @After
    fun tearDown() {
        server.close()
        scope.coroutineContext[Job]?.cancel()
    }

    private val address get() = server.url("/").toString()

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private val status = """{"needsSetup":false,"user":null}"""

    private fun gateRedirect() = MockResponse
        .Builder()
        .code(302)
        .addHeader("Location", "https://team.cloudflareaccess.com/cdn-cgi/access/login/mail.example.com")
        .build()

    /** The store writes on its own thread; wait for the file to catch up. */
    private fun eventually(check: () -> Boolean) = runBlocking {
        repeat(100) {
            if (check()) return@runBlocking
            delay(20)
        }
        check()
    }

    @Test
    fun `a DaMail server is ready, a gated one says what stands in front of it`() = runBlocking {
        server.enqueue(json(status))
        assertTrue(repo.probe(address) is ServerProbe.Ready)

        server.enqueue(gateRedirect())
        val gated = repo.probe(address) as ServerProbe.Gated
        assertEquals(GateProvider.Cloudflare, gated.info.provider)
        assertEquals("team.cloudflareaccess.com", gated.info.host)
        assertEquals("the redirect was not followed", 2, server.requestCount)
    }

    @Test
    fun `other answers are told apart`() = runBlocking {
        server.enqueue(json("""{"needsSetup":true,"user":null}"""))
        assertEquals(ServerProbe.Failed(SignInError.NeedsSetup), repo.probe(address))
        server.enqueue(MockResponse.Builder().code(404).body("nope").build())
        assertEquals(ServerProbe.Failed(SignInError.NotDamail), repo.probe(address))
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html").body("<html>a website</html>").build())
        assertEquals(ServerProbe.Failed(SignInError.NotDamail), repo.probe(address))
        assertEquals(ServerProbe.Failed(SignInError.InvalidUrl), repo.probe("   "))
    }

    @Test
    fun `a service token that works is kept and sent, one that does not is dropped`() = runBlocking {
        server.enqueue(gateRedirect())
        repo.probe(address)
        server.takeRequest()

        server.enqueue(MockResponse.Builder().code(403).addHeader("Content-Type", "text/html").body("Forbidden").build())
        val rejected = repo.verifyWithServiceToken("id-1", "wrong") as ServerProbe.Gated
        assertEquals(GateReason.TokenRejected, rejected.info.reason)
        assertNull("not kept", network.accessGate.serviceToken())
        server.takeRequest()

        server.enqueue(json(status))
        assertTrue(repo.verifyWithServiceToken(" id-1 ", " secret-1 ") is ServerProbe.Ready)
        val sent = server.takeRequest()
        assertEquals("id-1", sent.headers["CF-Access-Client-Id"])
        assertEquals("secret-1", sent.headers["CF-Access-Client-Secret"])
        eventually { store.loadToken() != null }
        assertEquals("id-1", store.loadToken()?.clientId)
        assertEquals("id-1", repo.lastGateClientId.first())
    }

    @Test
    fun `gate cookies from the browser are imported only when the gate lets them through`() = runBlocking {
        server.enqueue(gateRedirect())
        repo.probe(address)
        server.takeRequest()

        server.enqueue(gateRedirect())
        assertTrue(repo.verifyWithGateCookies("CF_AppSession=abc") is ServerProbe.Gated)
        assertTrue("dropped again", !network.cookieJar.hasGateCookies())

        server.enqueue(json(status))
        assertTrue(repo.verifyWithGateCookies("CF_Authorization=jwt; CF_Binding=b; dm_session=ignored") is ServerProbe.Ready)
        server.takeRequest() // the failed attempt's probe
        val kept = network.cookieJar.loadForRequest(server.url("/api/auth/status"))
        assertEquals(setOf("CF_Authorization", "CF_Binding"), kept.map { it.name }.toSet())
        assertEquals(1, network.accessGate.epoch.value)
    }

    @Test
    fun `a session the server ended keeps the gate, an explicit sign-out clears it`() = runBlocking {
        server.enqueue(json(status))
        repo.probe(address)
        server.enqueue(json(status))
        repo.verifyWithServiceToken("id", "secret")
        network.cookieJar.importGateCookies(
            app.damail.android.core.network.GateCookies.fromCookieHeader("CF_Authorization=x", server.url("/")),
        )
        store.save(Session(address, 1, "alice"))
        eventually { network.accessGate.serviceToken() != null }

        repo.signOut(keepGate = true)
        assertNotNull(network.accessGate.serviceToken())
        assertTrue(network.cookieJar.hasGateCookies())
        assertEquals("the server and user name stay to prefill the wizard", address to "alice", repo.lastSignIn.first())

        repo.signOut()
        assertNull(network.accessGate.serviceToken())
        assertTrue(!network.cookieJar.hasGateCookies())
        eventually { store.loadToken() == null }
        assertNull(store.loadToken())
    }

    @Test
    fun `signing in through a gate that closed reports the gate`() = runBlocking {
        server.enqueue(gateRedirect())
        val error = repo.signIn(address, "alice", "pw")
        assertTrue("got $error", error is SignInError.Gated)
    }

    @Test
    fun `signing in works with the gate's cookie and does not drop it`() = runBlocking {
        server.enqueue(json(status))
        repo.probe(address)
        network.cookieJar.importGateCookies(
            app.damail.android.core.network.GateCookies.fromCookieHeader("CF_Authorization=x", server.url("/")),
        )
        server.enqueue(json(status))
        server.enqueue(json("""{"id":7,"username":"alice","locale":"en"}"""))
        assertNull(repo.signIn(address, "alice", "pw"))
        server.takeRequest()
        server.takeRequest()
        val login = server.takeRequest()
        assertEquals("/api/auth/login", login.url.encodedPath)
        assertEquals("CF_Authorization=x", login.headers["Cookie"])
        assertTrue(network.cookieJar.hasGateCookies())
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

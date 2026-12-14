package app.damail.android.core.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCookieJarTest {
    private class Memory(var saved: List<Cookie> = emptyList()) : CookiePersistence {
        override fun load() = saved

        override fun save(cookies: List<Cookie>) {
            saved = cookies
        }
    }

    private val url = "https://mail.example.com/api/v1/accounts".toHttpUrl()
    private val soon = System.currentTimeMillis() + 3_600_000

    private fun cookie(name: String, host: String = "mail.example.com") =
        Cookie.Builder().name(name).value("v-$name").hostOnlyDomain(host).path("/").expiresAt(soon).build()

    @Test
    fun `session and gate cookies persist and can be cleared separately`() {
        val store = Memory()
        val jar = SessionCookieJar(store) { "mail.example.com" }
        jar.saveFromResponse(url, listOf(cookie("dm_session")))
        jar.importGateCookies(listOf(cookie("CF_Authorization")))
        assertTrue(jar.hasSession())
        assertTrue(jar.hasGateCookies())
        assertEquals(setOf("dm_session", "CF_Authorization"), jar.loadForRequest(url).map { it.name }.toSet())

        // A new process reads the same set back.
        val reloaded = SessionCookieJar(Memory(store.saved)) { "mail.example.com" }
        assertEquals(setOf("dm_session", "CF_Authorization"), reloaded.loadForRequest(url).map { it.name }.toSet())

        jar.clearSession()
        assertFalse(jar.hasSession())
        assertTrue(jar.hasGateCookies())
        assertEquals(listOf("CF_Authorization"), store.saved.map { it.name })

        jar.clearGate()
        assertFalse(jar.hasGateCookies())
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun `only the server host is in scope`() {
        val jar = SessionCookieJar(Memory()) { "mail.example.com" }
        val other = "https://sso.example.com/x".toHttpUrl()
        jar.saveFromResponse(other, listOf(cookie("sso", "sso.example.com")))
        assertTrue(jar.loadForRequest(other).isEmpty())
        jar.importGateCookies(listOf(cookie("CF_Authorization")))
        assertTrue("never sent to another host", jar.loadForRequest(other).isEmpty())
    }

    @Test
    fun `expired cookies are neither kept nor sent`() {
        val store = Memory()
        val jar = SessionCookieJar(store) { "mail.example.com" }
        jar.importGateCookies(
            listOf(Cookie.Builder().name("old").value("x").hostOnlyDomain("mail.example.com").path("/").expiresAt(1L).build()),
        )
        assertTrue(store.saved.isEmpty())
        assertTrue(jar.loadForRequest(url).isEmpty())
    }
}

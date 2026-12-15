package app.damail.android.core.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class GateCookiesTest {
    private val origin = "https://mail.example.com/".toHttpUrl()

    private fun jwt(exp: Long): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return "${enc.encodeToString(
            """{"alg":"RS256"}""".toByteArray(),
        )}.${enc.encodeToString("""{"exp":$exp,"email":"a@example.com"}""".toByteArray())}.sig"
    }

    @Test
    fun `cookies are rebuilt host-only for the server and the DaMail session is left out`() {
        val now = 1_000_000L
        val cookies = GateCookies.fromCookieHeader("CF_Authorization=abc; CF_Binding=xyz; dm_session=secret", origin, now)
        assertEquals(listOf("CF_Authorization", "CF_Binding"), cookies.map { it.name })
        cookies.forEach {
            assertTrue(it.hostOnly)
            assertEquals("mail.example.com", it.domain)
            assertEquals("/", it.path)
            assertTrue(it.secure)
            assertEquals(now + 30L * 24 * 3600 * 1000, it.expiresAt)
        }
    }

    @Test
    fun `a JWT cookie sets the expiry for all of them`() {
        val cookies = GateCookies.fromCookieHeader("CF_Authorization=${jwt(2_000_000_000)}; CF_AppSession=plain", origin, 1L)
        assertEquals(setOf(2_000_000_000_000L), cookies.map { it.expiresAt }.toSet())
    }

    @Test
    fun `http origins give cookies without Secure, and junk yields nothing`() {
        val cookies = GateCookies.fromCookieHeader("a=b", "http://mail.example.com/".toHttpUrl(), 1L)
        assertFalse(cookies.single().secure)
        assertTrue(GateCookies.fromCookieHeader(null, origin).isEmpty())
        assertTrue(GateCookies.fromCookieHeader("novalue; =x; ", origin).isEmpty())
    }

    @Test
    fun `jwt expiry is only read from three-part tokens with exp`() {
        assertNull(GateCookies.jwtExpiryMillis("abc"))
        assertNull(GateCookies.jwtExpiryMillis("a.b.c"))
        assertEquals(5_000L, GateCookies.jwtExpiryMillis(jwt(5)))
    }

    @Test
    fun `restored cookies keep their scope`() {
        val c: Cookie = GateCookies.fromCookieHeader("k=v", origin, 1L).single()
        assertTrue(c.matches("https://mail.example.com/api/v1/accounts".toHttpUrl()))
        assertFalse(c.matches("https://other.example.com/".toHttpUrl()))
        assertFalse(c.matches("https://sub.mail.example.com/".toHttpUrl()))
    }
}

package app.damail.android.feature.reader.security

import app.damail.android.core.model.MessageSecurity
import app.damail.android.core.model.Risk
import app.damail.android.core.model.SecurityLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkRiskTest {
    private fun security(verdict: Risk, vararg links: SecurityLink) = MessageSecurity(verdict = verdict, links = links.toList())

    private val ipLink =
        SecurityLink(
            href = "http://203.0.113.9/login",
            host = "203.0.113.9",
            text = "https://www.example.com/secure",
            flags = listOf("ip", "mismatch"),
        )

    @Test
    fun `safe links in safe mail open directly`() {
        assertNull(LinkRisk.check("https://example.com/page", security(Risk.Safe)))
        assertNull(LinkRisk.check("https://example.com/page", null))
    }

    @Test
    fun `a link the server flagged needs confirmation and carries the flags`() {
        val warning = LinkRisk.check("http://203.0.113.9/login", security(Risk.Suspicious, ipLink))
        assertNotNull(warning)
        assertEquals(listOf("ip", "mismatch"), warning!!.flags)
        assertEquals("203.0.113.9", warning.host)
        assertEquals("www.example.com", warning.shownHost)
        assertEquals(false, warning.dangerousMail)
    }

    @Test
    fun `other links of a suspicious mail are not flagged`() {
        assertNull(LinkRisk.check("https://example.com/ok", security(Risk.Suspicious, ipLink)))
    }

    @Test
    fun `every web link of a dangerous mail needs confirmation`() {
        val warning = LinkRisk.check("https://example.com/ok", security(Risk.Dangerous, ipLink))
        assertNotNull(warning)
        assertTrue(warning!!.dangerousMail)
        assertEquals("example.com", warning.mainDomain)
    }

    @Test
    fun `matching ignores a missing trailing slash`() {
        val link = SecurityLink(href = "https://bit.ly/", host = "bit.ly", text = "Click", flags = listOf("shortener"))
        assertNotNull(LinkRisk.check("https://bit.ly", security(Risk.Suspicious, link)))
    }

    @Test
    fun `redirect target is shown`() {
        val link =
            SecurityLink(
                href = "https://track.example.com/c?u=1",
                target = "https://evil.example.net/x",
                host = "evil.example.net",
                flags = listOf("lookalike"),
            )
        val warning = LinkRisk.check("https://track.example.com/c?u=1", security(Risk.Suspicious, link))
        assertEquals("https://evil.example.net/x", warning!!.target)
        assertEquals("evil.example.net", warning.host)
    }

    @Test
    fun `only http and https are links`() {
        assertNull(LinkRisk.check("mailto:a@example.com", security(Risk.Dangerous)))
        assertNull(LinkRisk.check("javascript:alert(1)", security(Risk.Dangerous)))
        assertNull(LinkRisk.check("intent://x#Intent;end", security(Risk.Dangerous)))
        assertNotNull(LinkRisk.check("//example.com/x", security(Risk.Dangerous)))
    }

    @Test
    fun `registrable domains handle common second level suffixes and ip hosts`() {
        assertEquals("example.com", LinkRisk.baseDomain("a.b.example.com"))
        assertEquals("example.co.uk", LinkRisk.baseDomain("www.example.co.uk"))
        assertEquals("example.com", LinkRisk.baseDomain("example.com"))
        assertEquals("203.0.113.9", LinkRisk.baseDomain("203.0.113.9"))
        assertEquals("[::1]".removeSurrounding("[", "]"), LinkRisk.baseDomain("[::1]"))
    }

    @Test
    fun `urls split around the registrable domain`() {
        assertEquals(
            UrlParts("https://", "login.secure.", "example.com", "/a?b=1"),
            LinkRisk.split("https://login.secure.example.com/a?b=1"),
        )
        assertEquals(UrlParts("https://user@", "", "example.com", ":8080/x"), LinkRisk.split("https://user@example.com:8080/x"))
        assertEquals(UrlParts("", "", "not a url", ""), LinkRisk.split("not a url"))
    }

    @Test
    fun `an at sign cannot hide the real host`() {
        val parts = LinkRisk.split("https://www.example.com@evil.example.net/login")
        assertEquals("https://www.example.com@", parts.before)
        assertEquals("evil.", parts.sub)
        assertEquals("example.net", parts.main)
        assertEquals("/login", parts.after)
    }
}

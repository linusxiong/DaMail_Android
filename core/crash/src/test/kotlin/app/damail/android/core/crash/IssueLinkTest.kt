package app.damail.android.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class IssueLinkTest {
    private fun decodedBody(url: String) = URLDecoder.decode(url.substringAfter("&body="), "UTF-8")

    @Test
    fun `a short report is carried whole in a code block`() {
        val r = report(message = "boom")
        val url = IssueLink.url(r, Redactor())
        assertTrue(url.startsWith("https://github.com/linusxiong/DaMail_Android/issues/new?title="))
        assertEquals(ReportText.format(r), decodedBody(url).removePrefix("```\n").removeSuffix("\n```\n"))
        assertEquals(
            "Crash: IllegalStateException: boom",
            URLDecoder.decode(url.substringAfter("title=").substringBefore("&body="), "UTF-8"),
        )
        assertFalse(url.contains(' '))
    }

    @Test
    fun `a huge report is cut to stay under the url limit`() {
        val frames = (1..3_000).map { StackFrame("app.damail.android.Deep$it", "run", "Deep.kt", it) }
        val r = report(message = "x ".repeat(5_000), frames = frames)
        val url = IssueLink.url(r, Redactor())
        assertTrue("length ${url.length}", url.length <= IssueLink.MAX_URL_LENGTH)
        assertTrue(url.length > IssueLink.MAX_URL_LENGTH - 500)
        val body = decodedBody(url)
        assertTrue(body.contains("... (cut)"))
        assertTrue(body.startsWith("```\nDaMail 0.1.0"))
        assertTrue(body.trimEnd().endsWith("```"))
    }

    @Test
    fun `non-latin text is encoded and not cut inside a character`() {
        val r = report(message = "失败了 😀 ".repeat(2_000))
        val url = IssueLink.url(r, Redactor())
        assertTrue(url.length <= IssueLink.MAX_URL_LENGTH)
        val body = decodedBody(url)
        assertFalse(body.contains('�'))
        var i = 0
        while (i < body.length) {
            if (body[i].isHighSurrogate()) {
                assertTrue(i + 1 < body.length && body[i + 1].isLowSurrogate())
                i += 2
            } else {
                assertFalse(body[i].isLowSurrogate())
                i++
            }
        }
    }

    @Test
    fun `the link carries the redacted report only`() {
        val url = IssueLink.url(report(message = "GET https://mail.example.com/x by alice@example.com"), Redactor())
        val decoded = URLDecoder.decode(url, "UTF-8")
        assertFalse(decoded.contains("example.com"))
        assertTrue(decoded.contains("GET <url> by <email>"))
    }

    @Test
    fun `titles name the kind and stay short`() {
        assertEquals("ANR", IssueLink.title(report(kind = CrashKind.Anr, type = "ApplicationNotResponding")))
        assertEquals("Native crash SIGABRT", IssueLink.title(report(kind = CrashKind.Native, type = "SIGABRT", message = null)))
        assertTrue(IssueLink.title(report(message = "m".repeat(500))).length <= 120)
        assertEquals("Crash: IllegalStateException: first", IssueLink.title(report(message = "first\nsecond")))
    }
}

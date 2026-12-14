package app.damail.android.feature.reader.html

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResourcePolicyTest {
    private val blocked = ResourcePolicy(messageId = 31, inlineIndexes = setOf(0, 2), allowRemote = false)
    private val remote = ResourcePolicy(messageId = 31, inlineIndexes = setOf(0, 2), allowRemote = true)

    @Test
    fun `the messages own inline attachments are served`() {
        assertEquals(ResourceDecision.ServeInline(0), blocked.decide(HtmlPreparer.inlineUrl(31, 0)))
        assertEquals(ResourceDecision.ServeInline(2), blocked.decide("https://damail.invalid/api/v1/messages/31/attachments/2"))
    }

    @Test
    fun `other attachments, other messages and other paths on the placeholder host are blocked`() {
        assertEquals(ResourceDecision.Block, blocked.decide(HtmlPreparer.inlineUrl(31, 1)))
        assertEquals(ResourceDecision.Block, blocked.decide(HtmlPreparer.inlineUrl(32, 0)))
        assertEquals(ResourceDecision.Block, blocked.decide("https://damail.invalid/api/v1/messages/31/raw"))
        assertEquals(ResourceDecision.Block, blocked.decide("https://damail.invalid/api/auth/status"))
        assertEquals(ResourceDecision.Block, blocked.decide("https://damail.invalid/api/v1/messages/31/attachments/0/extra"))
        assertEquals(ResourceDecision.Block, remote.decide("https://damail.invalid/favicon.ico"))
    }

    @Test
    fun `remote resources are blocked until images are allowed`() {
        assertEquals(ResourceDecision.Block, blocked.decide("https://tracker.example.com/pixel.gif"))
        assertEquals(ResourceDecision.Block, blocked.decide("http://tracker.example.com/pixel.gif"))
        assertEquals(ResourceDecision.Allow, remote.decide("https://tracker.example.com/pixel.gif"))
    }

    @Test
    fun `other schemes never load`() {
        for (url in listOf("cid:logo", "file:///etc/passwd", "content://x/y", "javascript:alert(1)", "ftp://example.com/a", "not a url")) {
            assertEquals(url, ResourceDecision.Block, remote.decide(url))
        }
    }

    @Test
    fun `data urls are fine`() {
        assertEquals(ResourceDecision.Allow, blocked.decide("data:image/png;base64,AAAA"))
    }

    @Test
    fun `inline image types come from the response, falling back to the declared type, svg never`() {
        assertEquals("image/png", inlineImageType("image/png", null))
        assertEquals("image/jpeg", inlineImageType("IMAGE/JPEG; charset=binary", "image/png"))
        assertEquals("image/webp", inlineImageType("application/octet-stream", "image/webp"))
        assertNull(inlineImageType("application/octet-stream", "image/svg+xml"))
        assertNull(inlineImageType("image/svg+xml", "image/svg+xml"))
        assertNull(inlineImageType("text/html", "text/html"))
        assertNull(inlineImageType(null, null))
    }

    @Test
    fun `plain text links stop before sentence punctuation`() {
        val text = "See https://example.com/a, or (https://example.com/b). Also https://en.example.org/wiki/Foo_(bar)!"
        val found = LinkText.ranges(text).map { text.substring(it) }
        assertEquals(listOf("https://example.com/a", "https://example.com/b", "https://en.example.org/wiki/Foo_(bar)"), found)
    }

    @Test
    fun `a bare scheme is not a link`() {
        assertEquals(emptyList<IntRange>(), LinkText.ranges("https:// and http://."))
    }

    @Test
    fun `mailto addresses are extracted and decoded`() {
        assertEquals("a@example.com", mailtoAddress("mailto:a@example.com"))
        assertEquals("a@example.com", mailtoAddress("MAILTO:a%40example.com?subject=Hi&body=x"))
        assertEquals("a@example.com", mailtoAddress("mailto:a@example.com,b@example.com"))
        assertNull(mailtoAddress("mailto:"))
        assertNull(mailtoAddress("https://example.com"))
        assertNull(mailtoAddress("mailto:nobody"))
    }
}

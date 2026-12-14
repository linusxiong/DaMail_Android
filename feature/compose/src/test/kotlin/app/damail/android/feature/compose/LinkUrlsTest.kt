package app.damail.android.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkUrlsTest {
    @Test
    fun `web and mail links are kept`() {
        assertEquals("https://example.com/a?b=1", LinkUrls.normalize(" https://example.com/a?b=1 "))
        assertEquals("http://example.com", LinkUrls.normalize("http://example.com"))
        assertEquals("mailto:a@example.com", LinkUrls.normalize("mailto:a@example.com"))
    }

    @Test
    fun `a bare domain gets https and an address becomes mailto`() {
        assertEquals("https://example.com/path", LinkUrls.normalize("example.com/path"))
        assertEquals("mailto:first.last@example.com", LinkUrls.normalize("first.last@example.com"))
    }

    @Test
    fun `anything else is refused`() {
        assertNull(LinkUrls.normalize(""))
        assertNull(LinkUrls.normalize("javascript:alert(1)"))
        assertNull(LinkUrls.normalize("data:text/html,x"))
        assertNull(LinkUrls.normalize("ftp://example.com"))
        assertNull(LinkUrls.normalize("two words.com"))
        assertNull(LinkUrls.normalize("localhost"))
        assertNull(LinkUrls.normalize("https://"))
    }
}

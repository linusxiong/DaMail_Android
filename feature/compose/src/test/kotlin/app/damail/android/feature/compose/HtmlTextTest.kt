package app.damail.android.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlTextTest {
    @Test
    fun `plain text becomes paragraphs with line breaks and escaping`() {
        assertEquals("<p>a &lt;b&gt;<br>c</p><p>d &amp; e</p>", HtmlText.fromPlain("a <b>\nc\n\nd & e"))
        assertEquals("", HtmlText.fromPlain(""))
    }

    @Test
    fun `html source reduces to readable text`() {
        val html = "<div><p>Hello <b>world</b></p><ul><li>one</li><li>two</li></ul><script>x()</script>" +
            "<p>See <a href=\"https://example.com/x\">here</a> &amp; &#33;</p></div>"
        assertEquals("Hello world\n\n• one\n• two\n\nSee here (https://example.com/x) & !", HtmlText.toPlain(html))
    }

    @Test
    fun `a link whose text is its address is not repeated`() {
        assertEquals("https://example.com", HtmlText.toPlain("<a href=\"https://example.com\">https://example.com</a>"))
    }

    @Test
    fun `pretty adds line breaks after block elements`() {
        assertEquals("<p>a</p>\n<p>b</p>", HtmlText.pretty("<p>a</p><p>b</p>"))
    }

    @Test
    fun `content the rich editor cannot show opens in source view`() {
        assertTrue(HtmlText.needsSourceView("<p>x</p><table><tr><td>1</td></tr></table>"))
        assertTrue(HtmlText.needsSourceView("<p><img src=\"data:image/png;base64,AAAA\"></p>"))
        assertTrue(HtmlText.needsSourceView("<style>p{}</style><p>x</p>"))
        assertFalse(HtmlText.needsSourceView("<p>plain <b>bold</b></p><ul><li>a</li></ul>"))
        assertFalse(HtmlText.needsSourceView(null))
    }
}

package app.damail.android.core.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MailtoLinkTest {
    private fun parse(uri: String, extras: MailtoLink.Extras = MailtoLink.Extras()) = MailtoLink.parse(uri, extras)!!

    @Test
    fun `only mailto links are accepted, in any case`() {
        assertNull(MailtoLink.parse("https://example.com"))
        assertNull(MailtoLink.parse("tel:123"))
        assertEquals("a@example.com", parse("MAILTO:a@example.com").to)
    }

    @Test
    fun `a bare mailto opens an empty composer`() {
        val route = parse("mailto:")
        assertNull(route.to)
        assertNull(route.subject)
        assertNull(route.body)
    }

    @Test
    fun `reads recipients, cc, bcc, subject and body`() {
        val route = parse(
            "mailto:ann@example.com,bob@example.com?cc=carol@example.com&bcc=dave@example.com" +
                "&subject=Hello%20World&body=Line%20one%0D%0ALine%20two",
        )
        assertEquals("ann@example.com,bob@example.com", route.to)
        assertEquals("carol@example.com", route.cc)
        assertEquals("dave@example.com", route.bcc)
        assertEquals("Hello World", route.subject)
        assertEquals("Line one\nLine two", route.body)
    }

    @Test
    fun `header names are case-insensitive and to= adds to the path recipients`() {
        val route = parse("mailto:a@example.com?TO=b@example.com&Subject=Hi&CC=c@example.com")
        assertEquals("a@example.com, b@example.com", route.to)
        assertEquals("c@example.com", route.cc)
        assertEquals("Hi", route.subject)
    }

    @Test
    fun `plus stays a plus and percent escapes decode as UTF-8`() {
        val route = parse("mailto:a+tag@example.com?subject=1%2B1%20%E2%82%AC%20caf%C3%A9&body=a+b")
        assertEquals("a+tag@example.com", route.to)
        assertEquals("1+1 € café", route.subject)
        assertEquals("a+b", route.body)
    }

    @Test
    fun `an encoded comma or ampersand stays inside its value`() {
        val route = parse("mailto:a@example.com?subject=Q%26A%2C%20part%202")
        assertEquals("Q&A, part 2", route.subject)
    }

    @Test
    fun `broken escapes stay as typed`() {
        assertEquals("100% sure %zz %", parse("mailto:a@example.com?subject=100%25%20sure%20%zz%20%").subject)
    }

    @Test
    fun `other header fields are ignored`() {
        val route = parse("mailto:a@example.com?from=evil@example.com&in-reply-to=%3Cx%3E&bcc=b@example.com&x-custom=1")
        assertEquals("a@example.com", route.to)
        assertEquals("b@example.com", route.bcc)
    }

    @Test
    fun `line breaks and control characters cannot leave the subject or body`() {
        val route = parse("mailto:a@example.com?subject=Hi%0D%0ABcc:%20evil@example.com%00&body=ok%00%07%0Dnext")
        assertEquals("Hi  Bcc: evil@example.com", route.subject)
        assertEquals("ok\nnext", route.body)
    }

    @Test
    fun `recipients with control characters or without an address are dropped`() {
        val route = parse("mailto:nobody?to=a%0A@example.com&cc=ok@example.com")
        assertNull(route.to)
        assertEquals("ok@example.com", route.cc)
    }

    @Test
    fun `first subject and body win, the fragment is ignored`() {
        val route = parse("mailto:a@example.com?subject=One&subject=Two&body=A&body=B#frag")
        assertEquals("One", route.subject)
        assertEquals("A", route.body)
    }

    @Test
    fun `values are capped`() {
        val route = parse("mailto:a@example.com?subject=${"x".repeat(5_000)}&body=${"y".repeat(30_000)}")
        assertEquals(998, route.subject!!.length)
        assertEquals(20_000, route.body!!.length)
        // Past the whole-link cap the rest is simply not read.
        assertNull(parse("mailto:a@example.com?subject=hi&" + "x=1&".repeat(20_000) + "body=late").body)
    }

    @Test
    fun `extras fill what the link leaves out`() {
        val extras = MailtoLink.Extras(
            to = listOf("b@example.com"),
            cc = listOf("c@example.com"),
            subject = "From extras",
            text = "Body from extras",
        )
        val route = parse("mailto:a@example.com", extras)
        assertEquals("a@example.com, b@example.com", route.to)
        assertEquals("c@example.com", route.cc)
        assertEquals("From extras", route.subject)
        assertEquals("Body from extras", route.body)
        assertEquals("Link wins", parse("mailto:?subject=Link%20wins", extras).subject)
    }
}

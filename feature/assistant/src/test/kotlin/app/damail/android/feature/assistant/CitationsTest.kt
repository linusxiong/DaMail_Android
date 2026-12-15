package app.damail.android.feature.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CitationsTest {
    @Test
    fun `cited ids are unique and in order of appearance`() {
        assertEquals(listOf(12L, 5L, 9L), citedMessageIds("Bills [#12] and [#5], again [#12], also [#9]."))
        assertEquals(emptyList<Long>(), citedMessageIds("No citations, only #12 and [12] and [#x]."))
    }

    @Test
    fun `citations become links with the app scheme`() {
        assertEquals("See [#12](${CITATION_SCHEME}12) now", withCitationLinks("See [#12] now"))
        assertEquals("[#1](${CITATION_SCHEME}1)[#2](${CITATION_SCHEME}2)", withCitationLinks("[#1][#2]"))
    }

    @Test
    fun `a citation that is already a link is left alone`() {
        assertEquals("[#12](https://example.com)", withCitationLinks("[#12](https://example.com)"))
    }

    @Test
    fun `a citation wrapped in a markdown link is flattened`() {
        assertEquals("Invoice [#7](${CITATION_SCHEME}7)", withCitationLinks("[Invoice [#7]](https://example.com/x)"))
    }

    @Test
    fun `half typed citation at the end is hidden only while streaming`() {
        assertEquals("Found it ", withCitationLinks("Found it [#", streaming = true))
        assertEquals("Found it ", withCitationLinks("Found it [#12", streaming = true))
        assertEquals("Found it ", withCitationLinks("Found it [", streaming = true))
        assertEquals("Found it [#12", withCitationLinks("Found it [#12", streaming = false))
        assertEquals("Found [#3](${CITATION_SCHEME}3)", withCitationLinks("Found [#3]", streaming = true))
    }

    @Test
    fun `only app links resolve to message ids`() {
        assertEquals(42L, citedMessageIdOf("${CITATION_SCHEME}42"))
        assertNull(citedMessageIdOf("https://example.com/42"))
        assertNull(citedMessageIdOf("${CITATION_SCHEME}abc"))
        assertNull(citedMessageIdOf("javascript:alert(1)"))
    }

    @Test
    fun `the first citation link of a table row is found`() {
        val row = "| Invoice [#23](${CITATION_SCHEME}23) and [#24](${CITATION_SCHEME}24) | Billing |"
        assertEquals(23L, firstCitationLinkId(row))
        assertNull(firstCitationLinkId("| Invoice | [site](https://example.com/damail-mail) |"))
        assertNull(firstCitationLinkId("| ${CITATION_SCHEME}abc |"))
    }
}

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
    fun `citations become numbered links with the app scheme`() {
        assertEquals("See [1](${CITATION_SCHEME}12) now", withCitationLinks("See [#12] now"))
        assertEquals("[1](${CITATION_SCHEME}41)[2](${CITATION_SCHEME}42)", withCitationLinks("[#41][#42]"))
    }

    @Test
    fun `numbers follow the first appearance and a repeated email keeps its number`() {
        assertEquals(
            "A [1](${CITATION_SCHEME}12), B [2](${CITATION_SCHEME}5), A again [1](${CITATION_SCHEME}12), C [3](${CITATION_SCHEME}9)",
            withCitationLinks("A [#12], B [#5], A again [#12], C [#9]"),
        )
    }

    @Test
    fun `numbers inside list items and table rows follow the same order`() {
        val answer =
            """
            - Rent due [#30]
            - Water bill [#31]

            | Email | Note |
            |---|---|
            | Water [#31] | late |
            | Gas [#32] | ok |
            """.trimIndent()
        val rewritten = withCitationLinks(answer)
        assertEquals(
            """
            - Rent due [1](${CITATION_SCHEME}30)
            - Water bill [2](${CITATION_SCHEME}31)

            | Email | Note |
            |---|---|
            | Water [2](${CITATION_SCHEME}31) | late |
            | Gas [3](${CITATION_SCHEME}32) | ok |
            """.trimIndent(),
            rewritten,
        )
    }

    @Test
    fun `a citation that is already a link is left alone`() {
        assertEquals("[#12](https://example.com)", withCitationLinks("[#12](https://example.com)"))
    }

    @Test
    fun `a citation wrapped in a markdown link is flattened`() {
        assertEquals("Invoice [1](${CITATION_SCHEME}7)", withCitationLinks("[Invoice [#7]](https://example.com/x)"))
    }

    @Test
    fun `half typed citation at the end is hidden only while streaming`() {
        assertEquals("Found it ", withCitationLinks("Found it [#", streaming = true))
        assertEquals("Found it ", withCitationLinks("Found it [#12", streaming = true))
        assertEquals("Found it ", withCitationLinks("Found it [", streaming = true))
        assertEquals("Found it [#12", withCitationLinks("Found it [#12", streaming = false))
        assertEquals("Found [1](${CITATION_SCHEME}3)", withCitationLinks("Found [#3]", streaming = true))
    }

    @Test
    fun `numbers do not change while the answer grows`() {
        val text = "First [#8] then [#3] and [#8] and [#6] later"
        val final = numbersIn(withCitationLinks(text, streaming = true))
        assertEquals(mapOf("8" to "1", "3" to "2", "6" to "3"), final)
        for (length in 0..text.length) {
            val partial = numbersIn(withCitationLinks(text.take(length), streaming = true))
            assertEquals("at $length", final.filterKeys { it in partial }, partial)
        }
    }

    @Test
    fun `a half typed citation never shows while its predecessors keep their numbers`() {
        assertEquals("Rent [1](${CITATION_SCHEME}30) and ", withCitationLinks("Rent [#30] and [#3", streaming = true))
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
        val row = "| Invoice [1](${CITATION_SCHEME}23) and [2](${CITATION_SCHEME}24) | Billing |"
        assertEquals(23L, firstCitationLinkId(row))
        assertNull(firstCitationLinkId("| Invoice | [site](https://example.com/damail-mail) |"))
        assertNull(firstCitationLinkId("| ${CITATION_SCHEME}abc |"))
    }

    @Test
    fun `an inline marker is told apart from every other link`() {
        assertEquals(CitationMarker(2, 31), citationMarkerOf("[2](${CITATION_SCHEME}31)"))
        assertNull(citationMarkerOf("[site](https://example.com)"))
        assertNull(citationMarkerOf("[2](${CITATION_SCHEME}abc)"))
        assertNull(citationMarkerOf("[#2](${CITATION_SCHEME}31)"))
        assertNull(citationMarkerOf("see [2](${CITATION_SCHEME}31)"))
    }

    /** Email id to the number written for it. */
    private fun numbersIn(markdown: String): Map<String, String> =
        Regex("""\[(\d+)]\(${Regex.escape(CITATION_SCHEME)}(\d+)\)""").findAll(markdown).associate {
            it.groupValues[2] to it.groupValues[1]
        }
}

package app.damail.android.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The collapsed quote hands the text layout only what its eight lines can show. */
class QuoteOpeningTest {
    @Test
    fun `a short text stays as it is`() {
        assertEquals("one\ntwo", "one\ntwo".opening(8))
        assertEquals("", "".opening(8))
    }

    @Test
    fun `a long text keeps one line more than is shown, for the ellipsis`() {
        val text = List(5_000) { "line $it" }.joinToString("\n")
        assertEquals(List(9) { "line $it" }.joinToString("\n"), text.opening(8))
    }

    @Test
    fun `lines without an end are cut as well`() {
        assertTrue("word ".repeat(100_000).opening(8).length <= 4_000)
        assertTrue(List(20) { "word ".repeat(10_000) }.joinToString("\n").opening(8).length <= 4_000)
    }
}

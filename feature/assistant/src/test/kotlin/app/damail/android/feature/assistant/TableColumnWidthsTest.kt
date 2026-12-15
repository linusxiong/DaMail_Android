package app.damail.android.feature.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TableColumnWidthsTest {
    private val floor = 100
    private val cap = 300

    @Test
    fun `a table that fits grows to the full width in proportion`() {
        val widths = tableColumnWidths(listOf(100, 200), available = 600, floor = floor, cap = cap)
        assertEquals(listOf(200, 400), widths)
    }

    @Test
    fun `an overwide table squeezes the widest columns first`() {
        // 4 columns, two short and two long, on a 500 px screen: the short ones keep their width.
        val widths = tableColumnWidths(listOf(300, 80, 90, 300), available = 500, floor = floor, cap = cap)
        assertEquals(80, widths[1])
        assertEquals(90, widths[2])
        assertEquals(widths[0], widths[3])
        assertTrue("fits the screen", widths.sum() <= 500)
        assertTrue("uses the screen", widths.sum() >= 490)
    }

    @Test
    fun `no column is squeezed below the floor unless it is naturally narrower`() {
        val widths = tableColumnWidths(listOf(300, 60, 300, 300), available = 460, floor = floor, cap = cap)
        assertEquals(60, widths[1])
        assertTrue(widths.filterIndexed { i, _ -> i != 1 }.all { it >= floor })
    }

    @Test
    fun `a table with too many columns keeps natural widths and scrolls, each capped`() {
        val widths = tableColumnWidths(listOf(500, 120, 150, 400, 90), available = 300, floor = floor, cap = cap)
        assertEquals(listOf(300, 120, 150, 300, 90), widths)
    }

    @Test
    fun `no columns, no widths`() {
        assertEquals(emptyList<Int>(), tableColumnWidths(emptyList(), 300, floor, cap))
    }
}

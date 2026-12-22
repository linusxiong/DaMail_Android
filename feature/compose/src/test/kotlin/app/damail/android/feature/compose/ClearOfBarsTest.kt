package app.damail.android.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Test

/** A 1000 px viewport with 100 px behind the top bar and 200 px behind the toolbar: 100..800 is free. */
class ClearOfBarsTest {
    private val spec = ClearOfBars(top = 100f, bottom = 200f)

    private fun distance(offset: Float, size: Float) = spec.calculateScrollDistance(offset, size, 1000f)

    @Test
    fun `a line between the bars does not scroll`() {
        assertEquals(0f, distance(100f, 50f), 0f)
        assertEquals(0f, distance(750f, 50f), 0f)
    }

    @Test
    fun `a line behind the toolbar moves up just enough`() = assertEquals(90f, distance(840f, 50f), 0f)

    @Test
    fun `a line behind the top bar moves down just enough`() = assertEquals(-40f, distance(60f, 50f), 0f)

    @Test
    fun `a field taller than the free room is left where it is`() = assertEquals(0f, distance(20f, 900f), 0f)
}

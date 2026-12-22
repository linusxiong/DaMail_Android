package app.damail.android.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThreadOrderTest {
    private val order = listOf("a", "b", "c")

    @Test fun `the neighbours follow the order of the list`() {
        assertEquals(Neighbours("a", "c"), neighboursOf(order, "b"))
    }

    @Test fun `there is none past either end`() {
        assertEquals(Neighbours(null, "b"), neighboursOf(order, "a"))
        assertEquals(Neighbours("b", null), neighboursOf(order, "c"))
    }

    @Test fun `a conversation from elsewhere has no neighbours at all`() {
        assertNull(neighboursOf(order, "x"))
        assertNull(neighboursOf(emptyList(), "a"))
    }

    @Test fun `only the conversation stepped to knows the direction, and only once`() {
        ThreadStep.begin("b", 1)
        assertEquals(0, ThreadStep.directionFor("a"))
        assertEquals(1, ThreadStep.directionFor("b"))
        ThreadStep.end("a")
        assertEquals(1, ThreadStep.directionFor("b"))
        ThreadStep.end("b")
        assertEquals(0, ThreadStep.directionFor("b"))
    }
}

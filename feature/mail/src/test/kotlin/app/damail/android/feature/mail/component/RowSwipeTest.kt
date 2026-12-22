package app.damail.android.feature.mail.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TestMonotonicFrameClock
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WIDTH = 1080f
private const val FRAME = 16L

/** What a row does after a full swipe is let go. Nothing here draws. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class RowSwipeTest {
    private val haptics = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
    }

    /**
     * Runs [block] with a row that has been pulled [pulled] of its width to the left; the row's action notes the time.
     * [asks]: an action that starts with a question instead of one that takes the row away.
     */
    private fun swiped(pulled: Float, asks: Boolean = false, block: TestScope.(RowSwipe, done: () -> Long?) -> Unit) = runTest {
        val scope = CoroutineScope(coroutineContext + TestMonotonicFrameClock(this) + Job())
        var done: Long? = null
        val density = Density(2.625f)
        val row = SwipeGroup(scope, density, haptics).row()
        row.width = WIDTH
        row.spec = SwipeSpec(hasStart = true, endCount = 3, endCommits = true)
        val icon = ImageVector.Builder("none", 1.dp, 1.dp, 1f, 1f).build()
        row.commit = SwipeButton(icon, "Archive", Color.Red, removes = !asks, asks = asks) { done = testScheduler.currentTime }
        row.start()
        row.drag.dispatchRawDelta(-WIDTH * pulled)
        try {
            block(row) { done }
        } finally {
            scope.cancel()
        }
    }

    private fun TestScope.frame() {
        advanceTimeBy(FRAME)
        runCurrent()
    }

    @Test fun `a row let go in motion goes on at the speed of the finger`() = swiped(0.65f) { row, _ ->
        val before = row.offset
        row.stop(velocity = -3000f)
        frame()
        frame()
        val moved = before - row.offset
        assertTrue("moved $moved px in two frames", moved > 3000f * FRAME / 1000)
    }

    @Test fun `a full swipe acts as soon as the row is out of sight`() = swiped(0.65f) { row, done ->
        row.stop(velocity = 0f)
        while (done() == null && testScheduler.currentTime < 2000) frame()
        assertTrue("after ${done()} ms", (done() ?: Long.MAX_VALUE) <= 280)
        assertEquals(-WIDTH, row.offset, 0f)
    }

    @Test fun `a row taken hold of again does not go`() = swiped(0.65f) { row, done ->
        row.stop(velocity = 0f)
        repeat(4) { frame() }
        row.start()
        frame() // the test clock still runs the frame that was asked for before
        val caught = row.offset
        assertTrue("on its way: $caught", caught < -0.65f * WIDTH && caught > -WIDTH)
        repeat(60) { frame() }
        assertEquals(caught, row.offset, 0f)
        assertEquals(null, done())
        row.drag.dispatchRawDelta(WIDTH * 0.5f)
        row.stop(velocity = 2000f)
        repeat(60) { frame() }
        assertEquals("let go towards its place, it returns", 0f, row.offset, 0f)
        assertEquals(null, done())
    }

    @Test fun `a row that has to ask goes back first, on from the speed of the finger`() = swiped(0.65f, asks = true) { row, done ->
        val let = row.offset
        row.stop(velocity = -3000f)
        frame()
        frame()
        assertTrue("it turns round instead of starting from a standstill: from $let to ${row.offset}", row.offset < let)
        while (done() == null && testScheduler.currentTime < 2000) {
            assertTrue("asked at ${row.offset}", row.offset > -WIDTH)
            frame()
        }
        assertTrue("asked after ${done()} ms", (done() ?: Long.MAX_VALUE) <= 300)
        assertEquals("in its place", 0f, row.offset, WIDTH * 0.01f)
        repeat(60) { frame() }
        assertEquals(0f, row.offset, 0f)
        assertEquals(0, row.side)
    }

    @Test fun `a row on its way back to ask can be taken hold of, and then does not ask`() = swiped(0.65f, asks = true) { row, done ->
        row.stop(velocity = 0f)
        repeat(4) { frame() }
        row.start()
        repeat(60) { frame() }
        assertTrue("held at ${row.offset}", row.offset < 0f)
        assertEquals(null, done())
    }

    @Test fun `it asks once`() {
        var asked = 0
        swiped(0.65f, asks = true) { row, _ ->
            row.run(SwipeButton(row.commit!!.icon, "Delete", Color.Red, asks = true) { asked++ })
            repeat(100) { frame() }
        }
        assertEquals(1, asked)
    }

    @Test fun `a row thrown back into its place does not show the buttons of the other side`() = swiped(0.65f, asks = true) { row, done ->
        row.stop(velocity = 9000f)
        repeat(60) {
            frame()
            assertTrue("side ${row.side} at ${row.offset}", row.side <= 0)
        }
        assertTrue(done() != null)
    }
}

package app.damail.android.feature.reader

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** When the page counts as standing still, which is what the WebViews wait for. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArrivingTest {
    @get:Rule val compose = createComposeRule()

    /** Where the page is in a page transition: -1 outside, 0 here, more below another page. */
    private val depth = mutableFloatStateOf(0f)
    private lateinit var arrived: () -> Boolean

    private fun show(thread: String = "t1") = compose.setContent {
        DamailTheme { Arriving(thread, { depth.floatValue }) { arrived = it } }
    }

    private fun arrivedAt(value: Float): Boolean {
        compose.runOnIdle { depth.floatValue = value }
        return compose.runOnIdle { arrived() }
    }

    @Test fun `a page that slides in has arrived when only the last pixels are missing, and stays`() {
        depth.floatValue = -1f
        show()
        assertEquals(listOf(false, false, true), listOf(-1f, -0.2f, -0.005f).map(::arrivedAt))
        // Going back: the text leaves with the page.
        assertTrue(arrivedAt(-0.7f))
    }

    @Test fun `a page that is there already, or built again below another one, does not wait`() {
        depth.floatValue = 1f
        compose.mainClock.autoAdvance = false
        show()
        assertTrue(arrived())
    }

    @Test fun `stepping to the next conversation waits for its own animation`() {
        ThreadStep.begin("t2", 1)
        compose.mainClock.autoAdvance = false
        show("t2")
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        assertFalse(arrived())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(arrived())
    }
}

package app.damail.android

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import app.damail.android.core.ui.navigation.MainTab
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text

/** The pager follows the navigator's selection, animating changes and never queueing them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class TabPagerTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var pager: PagerState
    private var tab by mutableStateOf(MainTab.Mail)

    private fun show(initialPage: Int = tab.ordinal) = compose.setContent {
        pager = rememberPagerState(initialPage = initialPage) { MainTab.entries.size }
        FollowSelectedTab(pager, tab)
        HorizontalPager(pager, userScrollEnabled = false, beyondViewportPageCount = 3) { Text("page $it") }
    }

    @Test
    fun `a selection change slides to the page`() {
        show()
        compose.waitForIdle()
        compose.runOnUiThread { tab = MainTab.Settings }
        compose.waitForIdle()
        assertEquals(MainTab.Settings.ordinal, pager.currentPage)
        assertEquals(0f, pager.currentPageOffsetFraction, 0f)
    }

    @Test
    fun `the slide is animated, not a jump`() {
        val positions = mutableListOf<Float>()
        compose.setContent {
            pager = rememberPagerState { MainTab.entries.size }
            FollowSelectedTab(pager, tab)
            LaunchedEffect(pager) { snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { positions += it } }
            HorizontalPager(pager, userScrollEnabled = false, beyondViewportPageCount = 3) { Text("page $it") }
        }
        compose.waitForIdle()
        compose.runOnUiThread { tab = MainTab.Home }
        compose.waitForIdle()
        assertEquals(MainTab.Home.ordinal, pager.currentPage)
        // Between the old page and the new one the pager passed through intermediate positions.
        assert(positions.any { it > 0.02f && it < 0.98f }) { "jumped: $positions" }
    }

    @Test
    fun `tapping through tabs quickly ends on the last one`() {
        show()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        for (next in listOf(MainTab.Home, MainTab.Assistant, MainTab.Settings, MainTab.Mail, MainTab.Assistant)) {
            compose.runOnUiThread { tab = next }
            compose.mainClock.advanceTimeBy(80)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(MainTab.Assistant.ordinal, pager.currentPage)
        assertEquals(0f, pager.currentPageOffsetFraction, 0f)
    }

    @Test
    fun `a pager restored on another page jumps on entering instead of animating`() {
        compose.mainClock.autoAdvance = false
        tab = MainTab.Mail
        show(initialPage = MainTab.Assistant.ordinal)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(MainTab.Mail.ordinal, pager.currentPage)
        assertEquals(0f, pager.currentPageOffsetFraction, 0f)
    }

    @Test
    fun `pages are composed ahead one by one, never while the screen is touched`() {
        val quiet = QuietTime(millis = 100)
        var count = -1
        compose.mainClock.autoAdvance = false
        compose.setContent { count = rememberPreloadedPages(max = 3, quiet) }

        fun advance(millis: Long) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(millis)
            compose.waitForIdle()
        }
        advance(50)
        assertEquals(0, count)
        advance(100)
        assertEquals(1, count)

        quiet.touched(down = true)
        advance(1000)
        assertEquals("a finger rests on the screen", 1, count)
        quiet.touched(down = false)
        advance(60)
        quiet.touched(down = false)
        advance(60)
        assertEquals("the pause starts over with every touch", 1, count)
        advance(1000)
        assertEquals(3, count)
    }

    private var revealed by mutableStateOf(false)

    private fun showDeferred() {
        compose.mainClock.autoAdvance = false
        compose.setContent { DeferredTabs({ revealed }, QuietTime(millis = 400)) { Text("tabs") } }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun tabs(): Int {
        compose.waitForIdle()
        return compose.onAllNodesWithText("tabs").fetchSemanticsNodes().size
    }

    @Test
    fun `the tabs under the inbox are composed a moment after the first frame`() {
        showDeferred()
        assertEquals(0, tabs())
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, tabs())
    }

    @Test
    fun `leaving the inbox at once shows the tabs without waiting`() {
        showDeferred()
        assertEquals(0, tabs())
        compose.runOnUiThread { revealed = true }
        compose.waitForIdle()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(1, tabs())
    }

    @Test
    fun `tabs that nothing covers are there in the first frame`() {
        revealed = true
        showDeferred()
        assertEquals(1, tabs())
    }
}

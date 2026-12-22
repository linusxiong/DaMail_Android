package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text

/**
 * The page container must never install a nested-scroll connection for a bar that is not rendered:
 * miuix's collapsing behavior would consume every upward drag and the content below would not scroll
 * (thread, message source, compose, and form pages, all `largeTitle = false`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PageScaffoldTest {
    @get:Rule val compose = createComposeRule()

    private fun show(blur: Boolean, content: @Composable () -> Unit) = compose.setContent { DamailTheme(blur = blur, content = content) }

    private fun swipeUp() = compose.onRoot().performTouchInput { swipeUp() }

    @Test
    fun `control - a bare scrolling column scrolls under the harness`() {
        lateinit var state: androidx.compose.foundation.ScrollState
        show(blur = false) {
            state = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(state)) { repeat(60) { Text("Row $it", Modifier.height(48.dp)) } }
        }
        compose.waitForIdle()
        swipeUp()
        compose.waitForIdle()
        assertTrue("harness cannot scroll: ${state.value}", state.value > 0)
    }

    @Test
    fun `a small title page scrolls its content`() {
        lateinit var state: androidx.compose.foundation.ScrollState
        show(blur = false) {
            state = rememberScrollState()
            PageScaffold(title = "Thread", onBack = null, largeTitle = false) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).verticalScroll(state)) {
                    repeat(60) { Text("Row $it", Modifier.height(48.dp)) }
                }
            }
        }
        compose.waitForIdle()
        swipeUp()
        compose.waitForIdle()
        assertTrue("content did not scroll: ${state.value}", state.value > 0)
    }

    @Test
    fun `a large title page scrolls its list under the bar`() {
        lateinit var state: LazyListState
        show(blur = false) {
            state = rememberLazyListState()
            PageScaffold(title = "Mail", onBack = null) { padding ->
                LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding) {
                    items(60) { Text("Row $it", Modifier.height(48.dp)) }
                }
            }
        }
        compose.waitForIdle()
        swipeUp()
        compose.waitForIdle()
        assertTrue("list did not scroll", state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)
    }

    @Test
    fun `the blurred bar does not change scrolling`() {
        lateinit var state: androidx.compose.foundation.ScrollState
        show(blur = true) {
            state = rememberScrollState()
            PageScaffold(title = "Thread", onBack = null, largeTitle = false) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).verticalScroll(state)) {
                    repeat(60) { Text("Row $it", Modifier.height(48.dp)) }
                }
            }
        }
        compose.waitForIdle()
        swipeUp()
        compose.waitForIdle()
        assertTrue("content did not scroll: ${state.value}", state.value > 0)
    }

    @Test
    fun `dragging down at the top of a pull-to-refresh list opens the collapsed title again`() {
        lateinit var state: LazyListState
        show(blur = false) {
            state = rememberLazyListState()
            PageScaffold(title = "Mail", onBack = null, barContent = {
                Box(Modifier.fillMaxWidth().height(20.dp).testTag("bar end"))
            }) { padding ->
                PullRefresh(onRefresh = {}, contentPadding = padding) {
                    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding) {
                        items(60) { Text("Row $it", Modifier.height(48.dp)) }
                    }
                }
            }
        }
        compose.waitForIdle()

        fun barHeight() = compose.onNodeWithTag("bar end", useUnmergedTree = true).getUnclippedBoundsInRoot().bottom
        val expanded = barHeight()
        compose.onRoot().performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f, durationMillis = 600) }
        compose.waitForIdle()
        assertTrue("title did not collapse: ${barHeight()} of $expanded", barHeight() < expanded)
        repeat(2) {
            compose.onRoot().performTouchInput { swipeDown(startY = centerY, endY = centerY + 500f, durationMillis = 600) }
            compose.waitForIdle()
        }
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(expanded, barHeight())
    }
}

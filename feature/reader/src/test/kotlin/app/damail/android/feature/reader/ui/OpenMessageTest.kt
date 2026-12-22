package app.damail.android.feature.reader.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.model.Insight
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.reader.FakeFiles
import app.damail.android.feature.reader.FakeReader
import app.damail.android.feature.reader.ThreadViewModel
import app.damail.android.feature.reader.message
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What a page of open messages costs, and how it moves. Under Robolectric a WebView has no height, as if it never loaded. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenMessageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val vm by lazy { ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1") }
    private val screen = ScreenActions({ _, _ -> }, {}, {}, {}, {}, { _, _ -> }, {})

    @Composable
    private fun Item(message: MessageDetail, expanded: Boolean = true, summarizing: Boolean = false, arrived: () -> Boolean = { true }) =
        MessageItem(message, expanded, true, null, false, false, false, summarizing, true, emptySet(), vm, screen, arrived)

    private fun webViews(view: View = compose.activity.window.decorView): Int = if (view is WebView) {
        1
    } else {
        (view as? ViewGroup)?.let { group -> (0 until group.childCount).sumOf { webViews(group.getChildAt(it)) } }
            ?: 0
    }

    private fun findWebView(view: View = compose.activity.window.decorView): WebView? = view as? WebView
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { findWebView(group.getChildAt(it)) } }

    /** Until the documents are prepared (on another thread) and the count has been the same for a while. */
    private fun settledWebViews(): Int {
        var last = -1
        var same = 0
        while (same < 5) {
            compose.waitForIdle()
            Thread.sleep(20)
            val now = webViews()
            same = if (now == last) same + 1 else 0
            last = now
        }
        return last
    }

    @Test fun `open messages far down the page get their webview when the page comes near`() {
        val graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
        lateinit var scroll: ScrollState
        val messages = (1L..12L).map { message(it) }
        compose.setContent {
            scroll = rememberScrollState()
            CompositionLocalProvider(LocalAppGraph provides graph) {
                DamailTheme { Column(Modifier.verticalScroll(scroll)) { messages.forEach { Item(it) } } }
            }
        }
        val atFirst = settledWebViews()
        assertTrue("$atFirst web views for the first screen", atFirst in 1..3)

        compose.runOnIdle { scroll.dispatchRawDelta(scroll.maxValue.toFloat()) }
        // All of them: what lies above the text being read must not change its height later.
        compose.waitUntil(15_000) { compose.waitForIdle().let { webViews() } == messages.size }
    }

    @Test fun `the webview waits for the page to arrive and then loads a document without an address`() {
        val graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
        val arrived = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalAppGraph provides graph) {
                DamailTheme { Column { Item(message(1), arrived = { arrived.value }) } }
            }
        }
        assertEquals(0, settledWebViews())
        compose.runOnIdle { arrived.value = true }
        compose.waitUntil(15_000) { compose.waitForIdle().let { webViews() } == 1 }
        val loaded = shadowOf(findWebView()).lastLoadDataWithBaseURL
        assertTrue("<p>" in loaded.data)
        // An http(s) address makes Chromium hold the first frame back for half a second.
        assertNull(loaded.baseUrl)
    }

    /** Into the middle of an animation. The clock is not advancing by itself. */
    private fun someFrames() = repeat(6) {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    @Test fun `the text glides when the summary arrives instead of jumping`() {
        val message = mutableStateOf(message(1, html = null))
        compose.setContent { DamailTheme { Column { Item(message.value, summarizing = message.value.insight == null) } } }
        fun top() = compose.onNodeWithText("text 1").fetchSemanticsNode().positionInRoot.y
        val before = top()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { message.value = message(1, html = null, insight = Insight(summary = "Line\n".repeat(6))) }
        someFrames()
        val under = top()
        compose.mainClock.autoAdvance = true
        val after = top()
        assertTrue("$before < $under < $after", under > before && under < after)
    }

    @Test fun `folding keeps the message until its room has closed`() {
        val expanded = mutableStateOf(true)
        compose.setContent {
            DamailTheme {
                Column {
                    Item(message(1, html = null).copy(text = "first line\n".repeat(20) + "end"), expanded.value)
                    Item(message(2), expanded = false)
                }
            }
        }
        fun top() = compose.onNodeWithText("Sender 2").fetchSemanticsNode().positionInRoot.y
        val open = top()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { expanded.value = false }
        someFrames()
        val under = top()
        compose.mainClock.autoAdvance = true
        val folded = top()
        assertTrue("$open > $under > $folded", under < open && under > folded)
        assertEquals(0, webViews())
    }
}

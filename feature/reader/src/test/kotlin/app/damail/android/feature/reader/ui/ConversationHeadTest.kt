package app.damail.android.feature.reader.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.model.Insight
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.reader.message
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversationHeadTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()

    /** The page keeps whether summaries are shown; this stands in for the setting. */
    private fun show(messages: List<MessageDetail>, shown: Boolean = true, working: Boolean = false) = compose.setContent {
        var visible by remember { mutableStateOf(shown) }
        val actions =
            SummaryActions(show = { visible = true }, hide = { visible = false }, analyze = { calls += "analyze" }, copy = { calls += it })
        DamailTheme { Scaffold { ConversationHead(messages, visible, working, actions) } }
    }

    private fun summarized(id: Long, text: String) = message(id, html = null, insight = Insight(summary = text))

    @Test fun `a summary the server has is there without asking`() {
        show(listOf(summarized(1, "The invoice is attached.")))
        compose.onNodeWithText("1 message").assertExists()
        compose.onNodeWithText("The invoice is attached.").assertExists()
        compose.onAllNodesWithText("Summarize").assertCountEquals(0)
    }

    @Test fun `hidden summaries come back with the button, without a new analysis`() {
        show(listOf(summarized(1, "The invoice is attached.")))
        compose.onNodeWithContentDescription("Summary options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Hide summary").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("The invoice is attached.").assertCountEquals(0)
        compose.onNodeWithText("Summarize").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("The invoice is attached.").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun `without a summary the button has one written`() {
        show(listOf(message(1, html = null)), shown = false)
        compose.onNodeWithText("Summarize").performClick()
        assertEquals(listOf("analyze"), calls)
    }

    @Test fun `while it is written the button makes way`() {
        show(listOf(message(1, html = null)), working = true)
        compose.onNodeWithText("Summarizing…").assertExists()
        compose.onAllNodesWithText("Summarize").assertCountEquals(0)
    }

    @Test fun `a conversation says who wrote what, the newest first to stay, and a tap shows the rest`() {
        show((1L..4L).map { summarized(it, "Point $it") })
        compose.onNodeWithText("4 messages").assertExists()
        compose.onAllNodesWithText("Sender 1  Point 1").assertCountEquals(0)
        compose.onNodeWithText("Sender 4  Point 4").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Sender 1  Point 1").assertExists()
    }

    @Test fun `the copy names the senders of a conversation only`() {
        assertEquals("Point 1", summaryText(listOf(summarized(1, " Point 1 "))))
        assertEquals("Sender 1: Point 1\nSender 2: Point 2", summaryText(listOf(summarized(1, "Point 1"), summarized(2, "Point 2"))))
    }
}

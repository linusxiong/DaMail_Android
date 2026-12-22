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
class MessageSummaryTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()

    /** The page keeps whether summaries are shown; this stands in for the setting. */
    private fun show(message: MessageDetail, shown: Boolean = true, working: Boolean = false) = compose.setContent {
        var visible by remember { mutableStateOf(shown) }
        val actions = SummaryActions(show = { visible = it }, analyze = { calls += "analyze" }, copy = { calls += it })
        DamailTheme { Scaffold { MessageSummary(message, visible, working, actions) } }
    }

    private val summarized = message(1, html = null, insight = Insight(summary = " The invoice is attached. "))

    private fun choose(item: String) {
        compose.onNodeWithContentDescription("Summary options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(item).performClick()
        compose.waitForIdle()
    }

    @Test fun `a summary the server has is there without asking, and its menu copies it`() {
        show(summarized)
        compose.onNodeWithText("The invoice is attached.").assertExists()
        compose.onAllNodesWithText("Summarize").assertCountEquals(0)
        choose("Copy")
        assertEquals(listOf("The invoice is attached."), calls)
    }

    @Test fun `hidden summaries come back with the button, without a new analysis`() {
        show(summarized)
        choose("Hide summary")
        compose.onAllNodesWithText("The invoice is attached.").assertCountEquals(0)
        compose.onNodeWithText("Summarize").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("The invoice is attached.").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun `without a summary the button has one written`() {
        show(message(1, html = null), shown = false)
        compose.onNodeWithText("Summarize").performClick()
        assertEquals(listOf("analyze"), calls)
    }

    @Test fun `while it is written the button makes way`() {
        show(message(1, html = null), working = true)
        compose.onNodeWithText("Summarizing…").assertExists()
        compose.onAllNodesWithText("Summarize").assertCountEquals(0)
    }

    @Test fun `a mail of one's own is not offered a summary`() {
        show(message(1, html = null).copy(folderSpecialUse = "\\Sent"))
        compose.onAllNodesWithText("Summarize").assertCountEquals(0)
    }
}

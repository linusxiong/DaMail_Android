package app.damail.android.feature.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.model.AssistantContext
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.model.Sender
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** The rows of the chat list: the question bubble and the answer with its thinking, sources and actions. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class ChatMessageViewsTest {
    @get:Rule val compose = createComposeRule()

    private val copied = mutableListOf<String>()
    private val shared = mutableListOf<String>()
    private val threads = mutableListOf<String>()
    private var retries = 0
    private val noLinks =
        object : UriHandler {
            override fun openUri(uri: String) = Unit
        }

    private fun answer(text: String, streaming: Boolean = false, thinking: String? = null, thinkingMs: Long? = null) =
        ChatMessage(1, AssistantMessage(AssistantRole.Assistant, text, thinking = thinking, thinkingMs = thinkingMs), streaming = streaming)

    private fun question(text: String, context: AssistantContext? = null) =
        ChatMessage(0, AssistantMessage(AssistantRole.User, text, context = context))

    /** The messages as a chat shows them: oldest first, the last one is the newest. */
    private fun show(vararg messages: ChatMessage) {
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold {
                    CompositionLocalProvider(LocalUriHandler provides noLinks) {
                        val markdown = rememberMarkdownStyle(noLinks)
                        val actions =
                            remember(markdown) {
                                ChatActions(
                                    markdown = markdown,
                                    onOpenThread = { threads += it },
                                    onCitation = {},
                                    known = { null },
                                    lookup = { id -> AssistantMessageRef(id, "thread-$id", "Subject $id", Sender("Sender $id", null), "") },
                                    onCopy = { copied += it },
                                    onShare = { shared += it },
                                    onRetry = { retries++ },
                                    onOpenOutbox = {},
                                )
                            }
                        Column {
                            messages.forEachIndexed { index, message ->
                                ChatMessageRow(message, isLast = index == messages.lastIndex, actions = actions)
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun waitForText(text: String, substring: Boolean = false) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `a finished answer can be copied and shared, and regenerated only when it is the last`() {
        show(answer("First answer"), answer("Second answer"))
        waitForText("Second answer")
        compose.onAllNodesWithContentDescription("Copy").assertCountEquals(2)
        compose.onAllNodesWithContentDescription("Share").assertCountEquals(2)
        compose.onAllNodesWithContentDescription("Regenerate").assertCountEquals(1)

        compose.onAllNodesWithContentDescription("Copy")[1].performClick()
        compose.onAllNodesWithContentDescription("Share")[0].performClick()
        compose.onNodeWithContentDescription("Regenerate").performClick()
        assertEquals(listOf("Second answer"), copied)
        assertEquals(listOf("First answer"), shared)
        assertEquals(1, retries)
    }

    @Test
    fun `an answer that is still coming has no actions, no sources and no thinking row`() {
        show(answer("Rent is due [#1]", streaming = true, thinking = "Let me check", thinkingMs = 3_000))
        waitForText("Rent is due", substring = true)
        compose.onNodeWithContentDescription("Copy").assertDoesNotExist()
        compose.onNodeWithText("Sources").assertDoesNotExist()
        compose.onNodeWithText("Thought for 3 seconds").assertDoesNotExist()
    }

    @Test
    fun `an answer lists the emails it cites`() {
        show(answer("Rent is due [#1] and water [#2]."))
        waitForText("Subject 2")
        compose.onNodeWithText("Sources").assertIsDisplayed()
        compose.onNodeWithText("Subject 1").assertIsDisplayed()
    }

    @Test
    fun `the thinking is collapsed to the time it took and opens on tap`() {
        show(answer("Done", thinking = "I should check the invoice first.", thinkingMs = 12_000))
        waitForText("Done")
        compose.onNodeWithText("I should check the invoice first.").assertDoesNotExist()
        compose.onNodeWithText("Thought for 12 seconds").performClick()
        compose.onNodeWithText("I should check the invoice first.").assertIsDisplayed()
    }

    @Test
    fun `thinking without a duration is called the thought process, and no thinking shows no row`() {
        show(answer("Done", thinking = "Hmm"), answer("Plain"))
        waitForText("Plain")
        compose.onNodeWithText("Thought process").assertIsDisplayed()
        compose.onAllNodes(hasText("Thought", substring = true)).assertCountEquals(1)
    }

    @Test
    fun `a question is shown with the email it was asked about, which opens its thread`() {
        show(question("Who wrote this?", AssistantContext("thread-7", "Invoice March")))
        compose.onNodeWithText("Who wrote this?").assertIsDisplayed()
        compose.onNodeWithText("Invoice March").performClick()
        assertEquals(listOf("thread-7"), threads)
    }
}

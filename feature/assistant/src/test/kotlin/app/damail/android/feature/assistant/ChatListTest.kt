package app.damail.android.feature.assistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * How the chat scrolls. The list is 600 dp high, the top bar takes 56 dp and the input 80 dp (plus the list's own
 * 8 dp), so rows are visible between 64 and 512 dp: 448 dp. A row's height is the number in its message text,
 * which keeps every size in the test explicit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class ChatListTest {
    @get:Rule val compose = createComposeRule()

    private var messages by mutableStateOf<List<ChatMessage>>(emptyList())
    private var inputHeight by mutableStateOf(INPUT.dp)

    /** The rows that were ever composed, in order: a list that opens at its end never composes the first rows. */
    private val composed = mutableListOf<Long>()

    /** Added to the last row after it was first measured, like markdown that is parsed a moment after the row shows. */
    private var late by mutableIntStateOf(0)

    private fun show() {
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Box(Modifier.size(width = 400.dp, height = LIST.dp)) {
                    ChatList(messages, PaddingValues(top = BAR.dp, bottom = inputHeight)) { message, isLast ->
                        val height = message.message.content.toInt() + if (isLast) late else 0
                        SideEffect { composed += message.key }
                        Box(Modifier.fillMaxWidth().height(height.dp).testTag("row-${message.key}"))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun question(key: Long, height: Int) = ChatMessage(key, AssistantMessage(AssistantRole.User, height.toString()))

    private fun reply(key: Long, height: Int, streaming: Boolean = false) =
        ChatMessage(key, AssistantMessage(AssistantRole.Assistant, height.toString()), streaming = streaming)

    /** [count] rows of 200 dp, question and reply alternating. */
    private fun history(count: Int) = (0 until count).map { if (it % 2 == 0) question(it.toLong(), 200) else reply(it.toLong(), 200) }

    private fun change(block: () -> Unit) {
        compose.runOnIdle(block)
        compose.waitForIdle()
    }

    /** Where a row really is, not the part of it that is on screen (`boundsInRoot` is clipped by the list). */
    private fun top(key: Long) = compose.onNodeWithTag("row-$key").fetchSemanticsNode().positionInRoot.y / compose.density.density

    private fun bottom(key: Long) = top(key) + compose.onNodeWithTag("row-$key").fetchSemanticsNode().size.height / compose.density.density

    private fun height(key: Long) = bottom(key) - top(key)

    private fun shown(key: Long) = compose.onAllNodesWithTag("row-$key").fetchSemanticsNodes().isNotEmpty()

    private fun jumpShown() = compose.onAllNodesWithContentDescription(JUMP).fetchSemanticsNodes().isNotEmpty()

    private fun scrollUp() {
        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        compose.waitForIdle()
    }

    /** What streaming does to the last row: replaces it with a longer one of the same key. */
    private fun stream(height: Int, streaming: Boolean = true) = change {
        messages = messages.dropLast(1) + reply(messages.last().key, height, streaming)
    }

    // ---- opening ----

    @Test
    fun `a conversation opens at its end`() {
        messages = history(12)
        show()
        assertEquals(VISIBLE_BOTTOM, bottom(11), 1f)
        assertFalse(shown(0))
        assertFalse("the top of the conversation was never shown", 0L in composed)
        assertFalse(jumpShown())
    }

    @Test
    fun `the end is already there on the first frame, also of a last row taller than the screen`() {
        messages = history(11) + reply(11, 1000)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Box(Modifier.size(width = 400.dp, height = LIST.dp)) {
                    ChatList(messages, PaddingValues(top = BAR.dp, bottom = INPUT.dp)) { message, _ ->
                        SideEffect { composed += message.key }
                        Box(Modifier.fillMaxWidth().height(message.message.content.toInt().dp).testTag("row-${message.key}"))
                    }
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(VISIBLE_BOTTOM, bottom(11), 1f)
        assertEquals("the last row's top is above the screen", true, top(11) < 0f)
        assertFalse("no frame showed the top of the conversation", 0L in composed)
    }

    @Test
    fun `the end follows the last row growing after the list opened`() {
        messages = history(12)
        show()
        change { late = 500 }
        assertEquals(VISIBLE_BOTTOM, bottom(11), 1f)
        assertFalse(jumpShown())
    }

    @Test
    fun `a short conversation opened from history has no empty space below its last answer`() {
        messages = listOf(question(0, 60), reply(1, 100))
        show()
        assertEquals(100f, height(1), 1f)
        assertEquals(64f, top(0), 1f)
    }

    // ---- sending ----

    @Test
    fun `a question sent goes to the top and the reply below it fills the screen`() {
        messages = history(6)
        show()
        change { messages = messages + question(6, 60) + reply(7, 20, streaming = true) }
        assertEquals(TOP, top(6), 1f)
        assertEquals(VISIBLE - 60f - GAP, height(7), 1f)
        assertEquals(VISIBLE_BOTTOM, bottom(7), 1f)
        assertFalse("nothing more below: no jump button", jumpShown())
    }

    @Test
    fun `the first question of a new chat is at the top with room for its reply`() {
        messages = listOf(question(0, 60), reply(1, 0, streaming = true))
        show()
        assertEquals(TOP, top(0), 1f)
        assertEquals(VISIBLE - 60f - GAP, height(1), 1f)
    }

    @Test
    fun `the list does not follow the answer while it streams`() {
        messages = history(6)
        show()
        change { messages = messages + question(6, 60) + reply(7, 20, streaming = true) }
        stream(900)
        assertEquals("the question stays where it was put", TOP, top(6), 1f)
        assertTrue("there is more to read below", jumpShown())
        stream(1500)
        assertEquals(TOP, top(6), 1f)
    }

    @Test
    fun `a reader at the end of a streaming answer is not pulled along either`() {
        messages = history(6)
        show()
        change { messages = messages + question(6, 60) + reply(7, 20, streaming = true) }
        stream(900)
        compose.onNodeWithContentDescription(JUMP).performClick()
        compose.waitForIdle()
        assertEquals(VISIBLE_BOTTOM, bottom(7), 1f)
        stream(1500)
        assertTrue("the answer grew below the screen", bottom(7) > VISIBLE_BOTTOM + 100f)
        assertTrue(jumpShown())
    }

    @Test
    fun `the room below the question stays when the answer is done`() {
        messages = history(6)
        show()
        change { messages = messages + question(6, 60) + reply(7, 20, streaming = true) }
        stream(40, streaming = false)
        assertEquals(TOP, top(6), 1f)
        assertEquals(VISIBLE - 60f - GAP, height(7), 1f)
        assertFalse(jumpShown())
    }

    @Test
    fun `a second question takes the room from the first answer`() {
        messages = history(6)
        show()
        change { messages = messages + question(6, 60) + reply(7, 20, streaming = true) }
        stream(40, streaming = false)
        change { messages = messages + question(8, 80) + reply(9, 20, streaming = true) }
        assertEquals(TOP, top(8), 1f)
        assertEquals("the old answer is as tall as its text again", 40f, height(7), 1f)
        assertEquals(VISIBLE - 80f - GAP, height(9), 1f)
    }

    @Test
    fun `an answer that fails right away does not cut the scroll to the question short`() {
        messages = history(6)
        show()
        change {
            messages = messages + question(6, 60) + reply(7, 20, streaming = true)
        }
        change { messages = messages.dropLast(1) + reply(7, 20, streaming = false) }
        assertEquals(TOP, top(6), 1f)
    }

    // ---- the jump button ----

    @Test
    fun `the jump button shows when there is more below and takes you to the end`() {
        messages = history(12)
        show()
        assertFalse(jumpShown())
        scrollUp()
        assertTrue(jumpShown())
        assertTrue("the end is out of sight", !shown(11) || bottom(11) > VISIBLE_BOTTOM)
        compose.onNodeWithContentDescription(JUMP).performClick()
        compose.waitForIdle()
        assertEquals(VISIBLE_BOTTOM, bottom(11), 1f)
        assertFalse(jumpShown())
    }

    @Test
    fun `the jump button reaches the end of a last row taller than the screen`() {
        messages = history(5) + reply(5, 1500)
        show()
        scrollUp()
        assertTrue(jumpShown())
        compose.onNodeWithContentDescription(JUMP).performClick()
        compose.waitForIdle()
        assertEquals(VISIBLE_BOTTOM, bottom(5), 1f)
    }

    // ---- keyboard and a growing input ----

    @Test
    fun `at the end the list stays at the end when the keyboard opens`() {
        messages = history(12)
        show()
        change { inputHeight = 380.dp }
        assertEquals(600f - 380f - 8f, bottom(11), 1f)
        change { inputHeight = INPUT.dp }
        assertEquals(VISIBLE_BOTTOM, bottom(11), 1f)
    }

    @Test
    fun `scrolled up the list keeps its position when the keyboard opens`() {
        messages = history(12)
        show()
        scrollUp()
        val key = (0L..11L).first { shown(it) && top(it) >= TOP - 1f }
        val before = top(key)
        change { inputHeight = 380.dp }
        assertEquals(before, top(key), 1f)
    }

    @Test
    fun `the question stays at the top when the keyboard opens during an answer`() {
        messages = history(6)
        show()
        change { messages = messages + question(6, 60) + reply(7, 20, streaming = true) }
        change { inputHeight = 380.dp }
        assertEquals(TOP, top(6), 1f)
        assertEquals(600f - 380f - 8f, bottom(7), 1f)
        change { inputHeight = INPUT.dp }
        assertEquals(TOP, top(6), 1f)
    }

    // ---- history refreshed from the server ----

    @Test
    fun `identical rows replaced by the server's copy do not move the list`() {
        messages = history(12)
        show()
        scrollUp()
        val key = (0L..11L).first { shown(it) && top(it) >= TOP - 1f }
        val before = top(key)
        change { messages = messages.map { it.copy(message = it.message.copy()) } }
        assertEquals(before, top(key), 1f)
        assertTrue(jumpShown())
    }

    @Test
    fun `rows appended while at the end show the end`() {
        messages = history(12)
        show()
        change { messages = messages + question(12, 100) + reply(13, 300) }
        assertEquals(VISIBLE_BOTTOM, bottom(13), 1f)
        assertFalse(jumpShown())
    }

    @Test
    fun `rows appended while scrolled up leave the position and offer the button`() {
        messages = history(12)
        show()
        scrollUp()
        val key = (0L..11L).first { shown(it) && top(it) >= TOP - 1f }
        val before = top(key)
        change { messages = messages + question(12, 100) + reply(13, 300) }
        assertEquals(before, top(key), 1f)
        assertTrue(jumpShown())
        assertFalse(shown(13))
    }

    // ---- the real rows ----

    @Test
    fun `the production list shows the real message rows`() {
        val handler =
            object : UriHandler {
                override fun openUri(uri: String) = Unit
            }
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Box(Modifier.size(width = 400.dp, height = LIST.dp)) {
                    val actions =
                        ChatActions(
                            markdown = rememberMarkdownStyle(handler),
                            onOpenThread = {},
                            onCitation = {},
                            known = { null },
                            lookup = { null },
                            onCopy = {},
                            onShare = {},
                            onRetry = {},
                            onOpenOutbox = {},
                        )
                    CompositionLocalProvider(LocalUriHandler provides handler) {
                        MessageList(
                            listOf(
                                ChatMessage(0, AssistantMessage(AssistantRole.User, "Which bills are due?")),
                                ChatMessage(1, AssistantMessage(AssistantRole.User, "And the newsletters?")),
                            ),
                            actions,
                            PaddingValues(top = BAR.dp, bottom = INPUT.dp),
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Which bills are due?").assertExists()
        compose.onNodeWithText("And the newsletters?").assertExists()
    }

    // ---- the helpers ----

    @Test
    fun `only a user message right above the streaming last row is the live question`() {
        val q = question(0, 10)
        assertNull(liveQuestionKey(emptyList()))
        assertNull(liveQuestionKey(listOf(q, reply(1, 10))))
        assertEquals(0L, liveQuestionKey(listOf(q, reply(1, 10, streaming = true))))
        assertNull("a streaming reply with no question above it", liveQuestionKey(listOf(reply(1, 10, streaming = true))))
        assertNull(liveQuestionKey(listOf(question(0, 10), question(1, 10), reply(2, 10))))
    }

    @Test
    fun `the reply is as tall as what is left below the question, never negative`() {
        assertEquals(500, replyMinHeight(visibleHeight = 700, questionHeight = 180, spacing = 20))
        assertEquals(0, replyMinHeight(visibleHeight = 300, questionHeight = 400, spacing = 20))
        assertEquals(0, replyMinHeight(visibleHeight = 0, questionHeight = 0, spacing = 20))
    }

    private companion object {
        const val LIST = 600
        const val BAR = 56
        const val INPUT = 80
        const val GAP = 12f
        const val TOP = 64f
        const val VISIBLE = 448f
        const val VISIBLE_BOTTOM = 512f
        const val JUMP = "Scroll to bottom"
    }
}

package app.damail.android.feature.assistant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.Sender
import app.damail.android.core.ui.theme.DamailTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** The list of emails under a finished answer. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class AnswerSourcesTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<Long>()
    private val looked = mutableListOf<Long>()

    private fun email(id: Long, subject: String, from: String) =
        AssistantMessageRef(id, "thread-$id", subject, Sender(from, null), "2026-03-02T10:00:00Z")

    private val emails =
        (1L..5L).associateWith { email(it, "Subject $it", "Sender $it") }

    private var known: (Long) -> AssistantMessageRef? = { null }

    private fun show(ids: List<Long>, lookup: suspend (Long) -> AssistantMessageRef? = { emails[it] }) {
        val recording: suspend (Long) -> AssistantMessageRef? = {
            looked += it
            lookup(it)
        }
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold { AnswerSources(ids, known, recording, onOpen = { opened += it }) }
            }
        }
    }

    @Test
    fun `rows show the subject and the sender of each email and open it on tap`() {
        show(listOf(2, 1))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Subject 2")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Sources").assertIsDisplayed()
        compose.onNodeWithText("Sender 2", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Subject 1").assertIsDisplayed()
        // The answer numbered the emails 1 and 2 by first appearance: the list keeps that order and those numbers.
        compose.onNodeWithText("1").assertIsDisplayed()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("Subject 1").performClick()
        compose.onNodeWithText("Subject 2").performClick()
        assertEquals(listOf(1L, 2L), opened)
    }

    @Test
    fun `an email that is gone shows as unavailable and does not open`() {
        show(listOf(1, 99))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Email no longer available")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Subject 1").assertIsDisplayed()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("Email no longer available").assertIsNotEnabled()
        compose.onNodeWithText("Email no longer available").performClick()
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `while an email loads its number shows and the row is already tappable`() {
        val gate = CompletableDeferred<AssistantMessageRef?>()
        show(listOf(3)) { gate.await() }
        compose.waitForIdle()
        compose.onNodeWithText("1").assertIsDisplayed()
        compose.onNodeWithText("Subject 3").assertDoesNotExist()
        gate.complete(emails.getValue(3))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Subject 3")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `an email looked up before is there at once`() {
        known = { emails[it] }
        show(listOf(3)) { awaitCancellation() }
        compose.onNodeWithText("Subject 3").assertIsDisplayed()
    }

    @Test
    fun `only the first three show, the rest after Show all, and only they are looked up`() {
        show(listOf(1, 2, 3, 4, 5))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Subject 3")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Show all (5)").assertIsDisplayed()
        compose.onNodeWithText("Subject 4").assertDoesNotExist()
        assertEquals(listOf(1L, 2L, 3L), looked.distinct().sorted())

        compose.onNodeWithText("Show all (5)").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Subject 5")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Subject 4").assertIsDisplayed()
        compose.onNodeWithText("Show all (5)").assertDoesNotExist()
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), looked.distinct().sorted())
    }

    @Test
    fun `three emails or fewer have no Show all`() {
        show(listOf(1, 2, 3))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Subject 3")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Show all (3)").assertDoesNotExist()
    }

    @Test
    fun `an answer that cites nothing has no sources`() {
        show(emptyList())
        compose.waitForIdle()
        compose.onNodeWithText("Sources").assertDoesNotExist()
    }
}

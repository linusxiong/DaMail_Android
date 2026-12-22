package app.damail.android.feature.mail.search

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.mail.data.MailNav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** Recent searches are rows: tap searches, a swipe to the left or a long press removes, one button clears all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class SuggestionListTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val picked = mutableListOf<Suggestion>()
    private val removed = mutableListOf<String>()
    private var cleared = 0
    private val longQuery = "from:someone.with.a.very.long.name@mail.example.com subject:" + "quarterly-report-".repeat(12)

    private fun show(history: List<String>, input: String = "") = compose.setContent {
        val groups =
            listOfNotNull(wordSearches(input, input.length)) +
                suggestions(input, input.length, SearchLang.En, MailNav(ready = true), history)
        DamailTheme {
            Scaffold {
                SuggestionList(
                    groups = groups,
                    lang = SearchLang.En,
                    contentPadding = PaddingValues(),
                    onPick = { picked += it },
                    onRemoveHistory = { removed += it },
                    onClearHistory = { cleared++ },
                    onDrag = {},
                )
            }
        }
    }

    @Test
    fun `tapping a recent search runs it`() {
        show(listOf("from:a@example.com", "is:unread"))
        compose.onNodeWithText("from:a@example.com").performClick()
        assertEquals(listOf(SuggestionKind.History to "from:a@example.com"), picked.map { it.kind to it.insert })
        assertEquals(emptyList<String>(), removed)
    }

    @Test
    fun `long pressing a recent search removes only that entry`() {
        show(listOf("from:a@example.com", "is:unread"))
        compose.onNodeWithText("from:a@example.com").performTouchInput { longClick() }
        assertEquals(listOf("from:a@example.com"), removed)
        assertEquals(emptyList<Suggestion>(), picked)
    }

    @Test
    fun `swiping a recent search to the left removes it`() {
        show(listOf("from:a@example.com", "is:unread"))
        compose.onNodeWithText("from:a@example.com").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf("from:a@example.com"), removed)
        assertEquals(emptyList<Suggestion>(), picked)
    }

    @Test
    fun `the clear button clears the history`() {
        show(listOf("from:a@example.com", "is:unread"))
        compose.onNodeWithContentDescription("Clear history").performClick()
        assertEquals(1, cleared)
    }

    @Test
    fun `a long history is folded so the quick filters stay in sight`() {
        show((1..8).map { "word$it" })
        compose.onNodeWithText("word$RECENT_COLLAPSED").assertExists()
        compose.onAllNodesWithText("word${RECENT_COLLAPSED + 1}").assertCountEquals(0)
        compose.onNodeWithText("Show all").performClick()
        compose.onNodeWithText("word8").assertExists()
        compose.onAllNodesWithText("Show all").assertCountEquals(0)
    }

    @Test
    fun `a very long query stays on one line inside the page`() {
        show(listOf(longQuery))
        val bounds = compose.onNodeWithText(longQuery).getBoundsInRoot()
        assertTrue("row is ${bounds.width} wide", bounds.width <= compose.onRoot().getBoundsInRoot().width)
        assertTrue("row is ${bounds.height} tall", bounds.height <= 56.dp)
    }

    @Test
    fun `a typed word can be searched as it is, as a sender or in the subject`() {
        show(emptyList(), input = "is:unread invoice")
        compose.onNodeWithText("From: invoice").performClick()
        compose.onNodeWithText("is:unread invoice").performClick()
        assertEquals(listOf("is:unread from:invoice", "is:unread invoice"), picked.map { it.insert })
        compose.onNodeWithText("Subject: invoice").assertExists()
    }
}

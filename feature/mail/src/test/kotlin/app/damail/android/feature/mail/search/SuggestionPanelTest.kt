package app.damail.android.feature.mail.search

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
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

/** The recent searches are a wall of chips: tap searches, long press removes, one icon clears all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class SuggestionPanelTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val picked = mutableListOf<Suggestion>()
    private val removed = mutableListOf<String>()
    private var cleared = 0
    private val longQuery = "from:someone.with.a.very.long.name@mail.example.com subject:" + "quarterly-report-".repeat(12)

    private fun show(history: List<String>) = compose.setContent {
        val groups = suggestions("", 0, SearchLang.En, MailNav(ready = true), history)
        DamailTheme {
            Scaffold {
                SuggestionPanel(
                    groups = groups,
                    lang = SearchLang.En,
                    bottomPadding = 0.dp,
                    onPick = { picked += it },
                    onRemoveHistory = { removed += it },
                    onClearHistory = { cleared++ },
                )
            }
        }
    }

    @Test
    fun `tapping a recent chip runs that search`() {
        show(listOf("from:a@example.com", "is:unread"))
        compose.onNodeWithText("from:a@example.com").performClick()
        assertEquals(listOf(SuggestionKind.History to "from:a@example.com"), picked.map { it.kind to it.insert })
        assertEquals(emptyList<String>(), removed)
    }

    @Test
    fun `long pressing a recent chip removes only that entry`() {
        show(listOf("from:a@example.com", "is:unread"))
        compose.onNodeWithText("from:a@example.com").performTouchInput { longClick() }
        assertEquals(listOf("from:a@example.com"), removed)
        assertEquals(emptyList<Suggestion>(), picked)
    }

    @Test
    fun `the clear icon clears the history and no chip has its own remove button`() {
        show(listOf("from:a@example.com", "is:unread"))
        compose.onAllNodesWithContentDescription("Remove from history").assertCountEquals(0)
        compose.onNodeWithContentDescription("Clear history").performClick()
        assertEquals(1, cleared)
    }

    @Test
    fun `a very long query cannot make a huge chip`() {
        show(listOf(longQuery))
        val width = compose.onNodeWithText(longQuery).getBoundsInRoot().width
        assertTrue("chip is $width wide", width <= 220.dp)
    }
}

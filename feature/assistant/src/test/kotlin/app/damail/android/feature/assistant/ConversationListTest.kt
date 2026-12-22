package app.damail.android.feature.assistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The conversation list: sections, excerpts, and rename and delete behind a swipe or a long press. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class ConversationListTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.now()
    private var conversations by mutableStateOf(
        listOf(
            AssistantConversationSummary(1, "Bills", now.toString()),
            AssistantConversationSummary(2, "Newsletters", now.minus(40, ChronoUnit.DAYS).toString()),
        ),
    )
    private val opened = mutableListOf<Long>()
    private val renamed = mutableListOf<Long>()
    private val deleted = mutableListOf<Long>()

    private fun show() {
        val actions =
            ConversationActions(
                onOpen = { opened += it },
                onRename = { renamed += it.id },
                onDelete = { deleted += it.id },
                knownExcerpt = { null },
                excerpt = { "Excerpt ${it.id}" },
            )
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold {
                    Box(Modifier.fillMaxSize()) { ConversationList(conversations, actions, PaddingValues(), onRefresh = {}) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun swipe(title: String) {
        compose.onNodeWithText(title, substring = true).performTouchInput { swipeLeft(startX = right - 1f, endX = left) }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `rows sit under the day they were last used, with the start of the last message`() {
        show()
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("Earlier").assertIsDisplayed()
        assertTrue("no heading without rows", !shown("Yesterday"))
        compose.onNodeWithText("Excerpt 1", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Excerpt 2", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a tap opens the conversation`() {
        show()
        compose.onNodeWithText("Bills", substring = true).performClick()
        assertEquals(listOf(1L), opened)
    }

    @Test
    fun `a swipe uncovers rename and delete`() {
        show()
        assertTrue(!shown("Delete"))
        swipe("Bills")
        compose.onNodeWithText("Delete").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(listOf(1L), deleted)
        assertTrue("the row closed again", !shown("Delete"))
        swipe("Newsletters")
        compose.onNodeWithText("Rename").performClick()
        assertEquals(listOf(2L), renamed)
    }

    @Test
    fun `a tap on an open row closes it instead of opening the conversation`() {
        show()
        swipe("Bills")
        compose.onNodeWithText("Bills", substring = true).performTouchInput {
            // Its visible part: the row has moved aside, so its start is off screen.
            click(Offset(right - 60f, centerY))
        }
        compose.waitForIdle()
        assertEquals(emptyList<Long>(), opened)
        assertTrue(!shown("Delete"))
    }

    @Test
    fun `only one row is open at a time`() {
        show()
        swipe("Bills")
        swipe("Newsletters")
        assertEquals(1, compose.onAllNodesWithText("Delete").fetchSemanticsNodes().size)
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf(2L), deleted)
    }

    @Test
    fun `a long press offers the same as a menu`() {
        show()
        compose.onNodeWithText("Bills", substring = true).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1L), renamed)
        assertEquals(emptyList<Long>(), opened)
    }

    @Test
    fun `a new section above the first one stays in view`() {
        conversations = List(60) { AssistantConversationSummary(it + 10L, "Old $it", now.minus(40, ChronoUnit.DAYS).toString()) }
        show()
        compose.onNodeWithText("Earlier").assertIsDisplayed()
        compose.runOnIdle { conversations = listOf(AssistantConversationSummary(1, "Asked on the web", now.toString())) + conversations }
        compose.waitForIdle()
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("Asked on the web", substring = true).assertIsDisplayed()
    }

    private val gateway = FakeGateway()

    private fun showPage() {
        gateway.list.value = conversations
        val vm = ConversationListViewModel(gateway)
        val navigator = Navigator(NavBackStack().also { it.add(Route.Main) })
        val restoring = StateRestorationTester(compose).also { this.restoring = it }
        restoring.setContent {
            CompositionLocalProvider(LocalNavigator provides navigator) {
                DamailTheme(dynamicColor = false) { Scaffold { ConversationListPage(vm, bottomInset = 0.dp) } }
            }
        }
        compose.waitForIdle()
    }

    private lateinit var restoring: StateRestorationTester

    @Test
    fun `a conversation is deleted after a yes, also when the screen was turned meanwhile`() {
        showPage()
        swipe("Bills")
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete this conversation?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertTrue(!shown("Delete this conversation?") && gateway.deletes.isEmpty())

        swipe("Bills")
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        restoring.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Delete this conversation?").assertIsDisplayed()
        assertTrue(gateway.deletes.isEmpty())
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1L), gateway.deletes)
        assertTrue(!shown("Delete this conversation?"))
    }

    @Test
    fun `renaming starts from the title each time and survives a turn of the screen`() {
        showPage()
        swipe("Bills")
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("Rent")
        restoring.emulateSavedInstanceStateRestore()
        compose.onNode(hasSetTextAction()).assertTextContains("Rent")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        swipe("Bills")
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertTextContains("Bills").performTextReplacement("Rent")
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1L to "Rent"), gateway.renames)
    }
}

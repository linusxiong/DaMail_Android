package app.damail.android.feature.mail.tabs

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabIcon
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.TAB_TRANSACTIONS
import app.damail.android.core.data.settings.TAB_UPDATES
import app.damail.android.core.ui.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class InboxTabEditScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var page: TabsPage

    private fun show(id: String?, labels: Int = 2, vararg tabs: InboxTabSpec) {
        page = TabsPage(compose, Route.InboxTabEdit(id), TabsMailApi(labels))
        if (tabs.isNotEmpty()) page.store { it.setInboxTabs(tabs.toList()) }
        page.show { InboxTabEditScreen(id) }
        page.awaitText("AI categories")
    }

    private fun choice(text: String) = compose.onNode(isToggleable() and hasText(text))

    private fun name() = compose.onNodeWithContentDescription("Name")

    private fun tab(id: String) = page.stored().inboxTabs.first { it.id == id }

    @Test fun `rows are checked, and name the tab they come from`() {
        show(TAB_UPDATES)
        choice("Notices").assertIsOn()
        choice("Work").assertIsOff().assertTextEquals("Work")
        choice("Shipping").assertIsOff().assertTextContains("Transactions")
        // The AI calls it spam, but it is in the inbox.
        choice("Spam").assertIsOff()

        choice("Shipping").performClick()
        choice("Label 1").performClick()
        page.await("both") { tab(TAB_UPDATES).let { "shipping" in it.categories && 1L in it.labels } }
        choice("Shipping").assertIsOn().assertTextEquals("Shipping")
        assertEquals(setOf("finance"), tab(TAB_TRANSACTIONS).categories)
    }

    @Test
    @Config(fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `with large text the other tab is named under the row's own name`() {
        show(TAB_UPDATES)
        val name = compose.onNodeWithText("Marketing", useUnmergedTree = true).getBoundsInRoot()
        val owner = compose.onNodeWithText("Promotions", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("$owner under $name", owner.top >= name.bottom && owner.left == name.left)
    }

    @Test fun `color and icon are stored at once`() {
        show(TAB_UPDATES)
        compose.onNodeWithContentDescription("Indigo").assertIsSelected()
        compose.onNodeWithContentDescription("Chat bubble").assertIsSelected()
        compose.onNodeWithContentDescription("Gray").performClick()
        compose.onNodeWithContentDescription("Truck").performClick()
        page.await("both") { tab(TAB_UPDATES).let { it.color == InboxTabColor.Gray && it.icon == InboxTabIcon.Shipping } }
        compose.onNodeWithContentDescription("Truck").assertIsSelected()
    }

    @Test fun `a default tab is renamed, and an emptied field gives its own name back`() {
        show(TAB_UPDATES)
        name().assertTextEquals("Updates")
        assertEquals("opening the page is not a change", DefaultInboxTabs, page.stored().inboxTabs)
        name().performTextReplacement("News")
        page.await("the name") { tab(TAB_UPDATES).name == "News" }
        name().performTextClearance()
        page.await("no name") { tab(TAB_UPDATES).name == null }
    }

    @Test fun `a name ends after twenty characters`() {
        show(TAB_UPDATES)
        name().performTextReplacement("Letters from far away places")
        page.await("the name") { tab(TAB_UPDATES).name == "Letters from far awa" }
        name().assertTextEquals("Letters from far awa")
    }

    @Test fun `deleting asks with the name and says where the mail goes`() {
        show(TAB_UPDATES)
        page.button("Delete category").performClick()
        page.awaitText("Delete “Updates”?")
        compose.onNodeWithText("Its mail goes back to “Primary”.").assertExists()
        page.button("Cancel").performClick()
        page.awaitGone("Delete “Updates”?")
        assertEquals(3, page.stored().inboxTabs.size)

        page.button("Delete category").performClick()
        page.awaitText("Delete “Updates”?")
        page.button("Delete").performClick()
        page.await("two tabs") { page.stored().inboxTabs == listOf(DefaultInboxTabs[0], DefaultInboxTabs[2]) }
        assertEquals(Route.Main, page.navigator.current())
    }

    @Test fun `a new tab needs a name and something in it`() {
        show(null)
        compose.onNodeWithText("New category").assertExists()
        assertEquals(0, page.count("Delete category"))
        page.button("Done").assertIsNotEnabled()
        choice("Work").performClick()
        page.button("Done").assertIsNotEnabled()
        name().performTextInput("Office")
        compose.waitForIdle()
        page.button("Done").assertIsEnabled().performClick()
        page.await("a fourth tab") { page.stored().inboxTabs.size == 4 }
        assertEquals("Office" to setOf("work"), page.stored().inboxTabs.last().let { it.name to it.categories })
        assertEquals(Route.Main, page.navigator.current())
    }

    @Test fun `leaving a started tab asks, leaving an empty one does not`() {
        show(null)
        choice("Work").performClick()
        page.await("the check") { choice("Work").fetchSemanticsNode().config[SemanticsProperties.ToggleableState] == ToggleableState.On }
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        page.awaitText("Discard this category?")
        page.button("Cancel").performClick()
        page.awaitGone("Discard this category?")
        assertEquals(Route.InboxTabEdit(null), page.navigator.current())

        compose.onNodeWithContentDescription("Back").performClick()
        page.awaitText("Discard this category?")
        page.button("Discard").performClick()
        page.await("the page to close") { page.navigator.current() == Route.Main }
        assertEquals(DefaultInboxTabs, page.stored().inboxTabs)
    }

    @Test fun `an empty new tab closes at once`() {
        show(null)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertEquals(Route.Main, page.navigator.current())
    }

    @Test fun `many labels are folded, those of the tab in front`() {
        show("x", labels = 24, InboxTabSpec("x", "Travel", labels = setOf(23L, 20L)))
        choice("Label 20").assertIsOn()
        choice("Label 23").assertIsOn()
        choice("Label 4").assertIsOff()
        assertEquals(0, page.count("Label 5"))
        page.button("Show all").performClick()
        page.awaitText("Label 24")
        assertEquals(0, page.count("Show all"))
    }

    @Test fun `without labels there is no such card`() {
        show(TAB_UPDATES, labels = 0)
        assertEquals(0, page.count("Labels"))
    }

    @Test fun `a tab that is gone closes the page`() {
        page = TabsPage(compose, Route.InboxTabEdit("gone"))
        page.show { InboxTabEditScreen("gone") }
        page.await("the page to close") { page.navigator.current() == Route.Main }
    }
}

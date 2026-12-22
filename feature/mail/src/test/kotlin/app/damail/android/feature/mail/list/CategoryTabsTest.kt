package app.damail.android.feature.mail.list

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.MAX_INBOX_TABS
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.mail.Recompositions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real fonts: the others measure every letter as one pixel
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xxhdpi")
class CategoryTabsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val width = 411.dp
    private var tabs by mutableStateOf(InboxTabs(DefaultInboxTabs, TAB_PRIMARY))

    private fun show(first: InboxTabs) {
        tabs = first
        compose.setContent { DamailTheme { CategoryTabs(tabs, onSelect = { tabs = tabs.copy(selected = it) }) } }
        compose.waitForIdle()
    }

    private fun bounds(name: String) = compose.onNodeWithContentDescription(name).getUnclippedBoundsInRoot()

    @Test fun `every tab can be selected and is in sight then`() {
        val many = (1..MAX_INBOX_TABS).map { InboxTabSpec("t$it", "Tab $it") }
        show(InboxTabs(many, TAB_PRIMARY))
        (many.indices.map { "Tab ${it + 1}" } + "All Mail").forEach { name ->
            compose.onNodeWithContentDescription(name).performClick()
            compose.waitForIdle()
            compose.onNodeWithContentDescription(name).assertIsSelected()
            val at = bounds(name)
            assertTrue("$name: $at", at.left >= 0.dp && at.right <= width)
        }
    }

    @Test fun `a long name ends in time for the next tab to stay in sight`() {
        val name = "Rechnungen und Versandbestätigungen vom letzten Jahr"
        show(InboxTabs(DefaultInboxTabs + InboxTabSpec("long", name), "long"))
        val at = bounds(name)
        assertTrue("$at", at.width <= width * 0.63f && at.width > width * 0.5f)
        assertTrue("$at", at.left >= 0.dp && bounds("All Mail").left < width)
    }

    @Test fun `until the settings are read there is only primary`() {
        show(InboxTabs(null, TAB_PRIMARY))
        compose.onNodeWithContentDescription("Primary").assertIsSelected()
        compose.onNodeWithContentDescription("All Mail").assertDoesNotExist()
    }

    @Test fun `a new dot draws its own tab only, another selection two`() {
        show(InboxTabs(DefaultInboxTabs, TAB_PRIMARY))
        val dot = Recompositions().during {
            tabs = tabs.copy(unread = setOf(DefaultInboxTabs[1].id))
            compose.waitForIdle()
        }
        assertEquals("$dot", 1, dot["Tab"])
        val selection = Recompositions().during {
            tabs = tabs.copy(selected = DefaultInboxTabs[0].id)
            compose.waitForIdle()
        }
        assertEquals("$selection", 2, selection["Tab"])
    }
}

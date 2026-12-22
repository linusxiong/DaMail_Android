package app.damail.android.feature.mail.tabs

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.MAX_INBOX_TABS
import app.damail.android.core.data.settings.TAB_PROMOTIONS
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class InboxTabsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val page by lazy { TabsPage(compose, Route.InboxTabs) }

    private fun show(vararg tabs: InboxTabSpec) {
        if (tabs.isNotEmpty()) page.store { it.setInboxTabs(tabs.toList()) }
        page.show { InboxTabsScreen() }
        page.awaitText("All Mail")
    }

    private fun row(text: String) = compose.onNodeWithText(text)

    private fun y(text: String) = row(text).fetchSemanticsNode().positionInRoot.y

    private fun storedOrder() = page.stored().inboxTabs.map { it.id }

    @Test fun `tabs show what is in them and open, the outer two are fixed`() {
        show(DefaultInboxTabs[0], InboxTabSpec("x", "Travel", labels = setOf(2L)), InboxTabSpec("y", "Later"))
        page.awaitText("Label 2")
        row("Transactions").assertTextContains("Bills, Shipping")
        row("Later").assertTextContains("None")
        row("Primary").assertHasNoClickAction()
        row("All Mail").assertHasNoClickAction()
        row("Travel").performClick()
        assertEquals(Route.InboxTabEdit("x"), page.navigator.current())
        row("Add category").performClick()
        assertEquals(Route.InboxTabEdit(null), page.navigator.current())
    }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h2400dp-xxhdpi")
    fun `in Chinese`() {
        page.show { InboxTabsScreen() }
        page.awaitText("Bills、Shipping")
        compose.onNode(hasText("收件箱分类") and isHeading()).assertExists()
        assertEquals("第 1 个，共 3 个", row("交易").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        row("添加分类").assertExists()
    }

    @Test fun `a row follows the finger from its handle and is stored where it is let go`() {
        show()
        val first = y("Transactions")
        val step = y("Updates") - first
        row("Transactions").performTouchInput {
            down(Offset(width - 30.dp.toPx(), centerY))
            moveBy(Offset(0f, step * 0.4f))
        }
        compose.waitForIdle()
        assertEquals("from the first pixel on", first + step * 0.4f, y("Transactions"), 1f)
        assertEquals("not halfway yet", first + step, y("Updates"), 1f)

        row("Transactions").performTouchInput { moveBy(Offset(0f, step * 1.2f)) }
        compose.waitForIdle()
        assertEquals(first + step * 1.6f, y("Transactions"), 1f)
        assertEquals(first, y("Updates"), 1f)
        assertEquals(first + step, y("Promotions"), 1f)
        assertEquals("stored when it is let go", DefaultInboxTabs, page.stored().inboxTabs)

        row("Transactions").performTouchInput { up() }
        page.await("the new order") { storedOrder() == listOf(TAB_UPDATES, TAB_PROMOTIONS, TAB_TRANSACTIONS) }
        compose.waitForIdle()
        assertEquals(first + step * 2, y("Transactions"), 1f)
        assertEquals("a drag is not a tap", Route.InboxTabs, page.navigator.current())
    }

    @Test fun `a row stays between Primary and All Mail`() {
        show()
        val last = y("Promotions")
        row("Transactions").performTouchInput {
            down(Offset(width - 30.dp.toPx(), centerY))
            moveBy(Offset(0f, 2000f))
        }
        compose.waitForIdle()
        assertEquals(last, y("Transactions"), 1f)
        assertTrue(y("All Mail") > last)
        row("Transactions").performTouchInput { up() }
    }

    @Test fun `a row can be caught again while it settles`() {
        show()
        val first = y("Transactions")
        val step = y("Updates") - first
        compose.mainClock.autoAdvance = false
        row("Transactions").performTouchInput {
            down(Offset(width - 30.dp.toPx(), centerY))
            moveBy(Offset(0f, step * 0.4f))
            up()
        }
        compose.mainClock.advanceTimeBy(48)
        val falling = y("Transactions")
        assertTrue("on its way back: $falling", falling > first + 1 && falling < first + step * 0.4f)
        row("Transactions").performTouchInput { down(Offset(width - 30.dp.toPx(), centerY)) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals("held where it was caught", falling, y("Transactions"), 1f)
        row("Transactions").performTouchInput { moveBy(Offset(0f, 10f)) }
        compose.mainClock.advanceTimeBy(32)
        assertEquals(falling + 10f, y("Transactions"), 1f)
        row("Transactions").performTouchInput { up() }
        compose.mainClock.autoAdvance = true
    }

    @Test fun `a long press picks the row up as well`() {
        show()
        val step = y("Updates") - y("Transactions")
        row("Transactions").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals("letting go after a long press is not a tap", Route.InboxTabs, page.navigator.current())
        row("Promotions").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, -step * 0.8f))
            up()
        }
        page.await("the new order") { storedOrder() == listOf(TAB_TRANSACTIONS, TAB_PROMOTIONS, TAB_UPDATES) }
        assertEquals(Route.InboxTabs, page.navigator.current())
    }

    @Test fun `a screen reader moves rows with actions`() {
        show()
        fun actions(text: String) = row(text).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Move down"), actions("Transactions").map { it.label })
        assertEquals(listOf("Move up", "Move down"), actions("Updates").map { it.label })
        assertEquals(listOf("Move up"), actions("Promotions").map { it.label })
        compose.runOnUiThread { actions("Transactions").single().action() }
        page.await("the new order") { storedOrder() == listOf(TAB_UPDATES, TAB_TRANSACTIONS, TAB_PROMOTIONS) }
        page.await("the new place") {
            row("Transactions").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) == "2 of 3"
        }
    }

    @Test fun `without categories there is only the switch`() {
        show()
        row("Categories").performClick()
        page.awaitGone("All Mail")
        page.awaitGone("Add category")
        assertEquals(false, page.stored().mailCategories)
        row("Categories").performClick()
        page.awaitText("All Mail")
    }

    @Test fun `restoring the defaults asks first`() {
        show(DefaultInboxTabs[2], DefaultInboxTabs[0], InboxTabSpec("x", "Travel"))
        row("Restore defaults").performClick()
        page.awaitText("Restore the default categories?")
        row("Cancel").performClick()
        page.awaitGone("Restore the default categories?")
        assertEquals(listOf(TAB_PROMOTIONS, TAB_TRANSACTIONS, "x"), storedOrder())

        row("Restore defaults").performClick()
        page.awaitText("Restore")
        row("Restore").performClick()
        page.awaitGone("Travel")
        page.awaitGone("Restore defaults")
        assertEquals(DefaultInboxTabs, page.stored().inboxTabs)
    }

    @Test
    @Config(qualifiers = "w411dp-h560dp-xxhdpi")
    fun `the page scrolls while a row is held at its edge`() {
        show(*Array(MAX_INBOX_TABS) { InboxTabSpec("t$it", "Tab $it") })
        val bottom = compose.activity.window.decorView.height
        row("Tab 0").performTouchInput {
            down(Offset(width - 30.dp.toPx(), centerY))
            moveBy(Offset(0f, bottom - y("Tab 0") - height))
        }
        // The finger does not move any more.
        compose.waitForIdle()
        row("Tab 0").performTouchInput { up() }
        page.await("the last place") { storedOrder().last() == "t0" }
        compose.waitForIdle()
        assertTrue("it can be seen where it was let go", y("Tab 0") in 0f..bottom.toFloat())
    }

    @Test fun `a full row takes no more`() {
        show(*Array(MAX_INBOX_TABS) { InboxTabSpec("t$it", "Tab $it") })
        page.awaitGone("Add category")
    }
}

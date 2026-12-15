package app.damail.android.feature.mail.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.CountPair
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.feature.mail.search.labelQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/**
 * The drawer through the root popup host: it opens, shows realistic data (many labels with long names, several
 * mailboxes), applies a row and asks to close. Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class MailDrawerTest {
    @get:Rule val compose = createComposeRule()

    private val accounts =
        listOf(
            AccountSummary(1, "Work", "work@example.com", inboxUnread = 12),
            AccountSummary(
                2,
                "Home with a rather long mailbox name that must not push the counter away",
                "home@example.com",
                inboxUnread = 0,
            ),
            AccountSummary(3, "Third", "third@example.com", inboxUnread = 1),
        )
    private val folders =
        listOf(
            Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox"),
            Folder(11, 1, "Sent", "Sent", specialUse = "\\Sent", localCount = 7),
            Folder(12, 1, "Projects", "Projects", unreadCount = 2, localCount = 9),
            Folder(20, 2, "INBOX", "INBOX", specialUse = "\\Inbox"),
        )
    private val labels =
        (1..30).map {
            Label(
                it.toLong(),
                "Label $it ${"very long label name ".repeat(3)}",
                color = "green",
                pinned = true,
                total = it,
                unread = it % 3,
            )
        }
    private val nav =
        MailNav(
            accounts = accounts,
            folders = folders,
            labels = labels,
            categories = listOf(MailCategory("work", "Work", color = "blue")),
            stats = MailStats(inboxUnreadTotal = 13, starredTotal = 2, categories = mapOf("work" to CountPair(total = 6, unread = 2))),
            ready = true,
        )

    private var show by mutableStateOf(true)
    private var current by mutableStateOf(MailFilter())
    private val picked = mutableListOf<MailFilter>()
    private var dismissed = 0

    private fun setContent() = compose.setContent {
        DamailTheme {
            // The root Scaffold of the app: the drawer is rendered by its popup host.
            Scaffold {
                MailDrawer(
                    show = show,
                    nav = nav,
                    current = current,
                    lang = SearchLang.En,
                    onPick = { picked += it },
                    onDismiss = {
                        dismissed++
                        show = false
                    },
                )
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForGone(text: String) {
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun `it shows the header, the views and the first sections`() {
        setContent()
        waitForText("Inbox")
        compose.onNodeWithText("DaMail").assertExists()
        compose.onNodeWithText("Starred").assertExists()
        compose.onNodeWithText("Needs reply").assertExists()
        compose.onNodeWithText("Categories").assertExists()
        compose.onNodeWithText("Work").assertExists()
    }

    @Test fun `the current list is the selected row`() {
        current = MailFilter(view = MailView.Starred)
        setContent()
        waitForText("Starred")
        compose.onNodeWithText("Starred").assertIsSelected()
    }

    @Test fun `choosing a row hands its filter to the caller`() {
        setContent()
        waitForText("Starred")
        compose.onNodeWithText("Starred").performClick()
        compose.waitForIdle()
        assertEquals(listOf(MailFilter(view = MailView.Starred)), picked)
    }

    @Test fun `a long label list scrolls and a label applies its search`() {
        setContent()
        waitForText("Labels")
        val last = "Label 30 very long label name very long label name very long label name"
        compose.onNode(
            androidx.compose.ui.test.hasScrollAction(),
        ).performScrollToNode(androidx.compose.ui.test.hasText(last, substring = true))
        compose.onNode(androidx.compose.ui.test.hasText(last, substring = true)).performClick()
        compose.waitForIdle()
        assertEquals(listOf(MailFilter(view = MailView.All, query = labelQuery(labels.last().name))), picked)
    }

    @Test fun `a mailbox expands to its folders without being picked`() {
        setContent()
        waitForText("Labels")
        compose.onNode(androidx.compose.ui.test.hasScrollAction()).performScrollToNode(androidx.compose.ui.test.hasText("Third"))
        assertTrue(compose.onAllNodesWithText("Projects").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Work").performClick()
        waitForText("Projects")
        assertTrue("the chevron only expands", picked.isEmpty())
        compose.onNodeWithText("Projects").performClick()
        compose.waitForIdle()
        assertEquals(listOf(MailFilter(view = null, folderId = 12)), picked)
    }

    @Test fun `the mailbox of the current list starts expanded`() {
        current = MailFilter(view = null, folderId = 12)
        setContent()
        // The selection is far down the list: the drawer opens scrolled to it.
        waitForText("Projects")
        compose.onNodeWithText("Projects").assertIsSelected()
    }

    @Test fun `a tap on the scrim asks to close, a tap on the panel does not`() {
        setContent()
        waitForText("Inbox")
        compose.onNodeWithText("DaMail").performClick()
        compose.waitForIdle()
        assertEquals(0, dismissed)
        // The panel is 80% of 411 dp wide: the far right edge is the scrim.
        compose.onRoot().performTouchInput { click(Offset(width - 8f, height / 2f)) }
        compose.waitForIdle()
        assertEquals(1, dismissed)
        waitForGone("Inbox")
    }

    @Test fun `closing removes the drawer and it opens again`() {
        setContent()
        waitForText("Inbox")
        compose.runOnIdle { show = false }
        waitForGone("Inbox")
        compose.runOnIdle { show = true }
        waitForText("Inbox")
    }
}

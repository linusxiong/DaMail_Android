package app.damail.android.feature.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.model.OverviewData
import app.damail.android.core.model.OverviewReport
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.DamailJson
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.home.overview.OverviewScreen
import app.damail.android.feature.home.overview.OverviewUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavBackStack

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class OverviewScreenTest {
    @get:Rule val compose = createComposeRule()
    private val opened = mutableListOf<Route>()

    private fun stats(risky: Int = 1) = DamailJson.decodeFromString(MailStats.serializer(), Fixtures.STATS).copy(riskyUnread = risky)

    private fun overview() = OverviewData(
        needsReply = DamailJson.decodeFromString(ThreadPage.serializer(), Fixtures.threads("a1")).items,
        needsReplyCount = 1,
        dailyReport = OverviewReport(4, "2026-12-14T08:00:00Z", "- Quiet day", emptyList()),
    )

    private fun show(state: OverviewUiState) {
        compose.setContent {
            CompositionLocalProvider(LocalNavigator provides Navigator(NavBackStack().also { it.add(Route.Main) })) {
                DamailTheme {
                    Scaffold { OverviewScreen(state, bottomInset = 0.dp, onRefresh = {}, onRetry = {}, onOpen = { opened += it }) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun open(text: String): Route {
        opened.clear()
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
        return opened.single()
    }

    @Test fun `every entry of the page opens its destination`() {
        show(OverviewUiState(stats = stats(), overview = overview(), refreshing = false))
        assertEquals(Route.Mailboxes, open("Sync failed for bob@local.test"))
        assertEquals(Route.Report(4), open("Today's summary"))
        assertEquals(Route.Mailbox(MailFilter(MailView.Risky)), open("Risky unread"))
        assertEquals(Route.Thread("a1"), open("Subject a1"))
        assertEquals(Route.Analytics, open("Stats"))
        assertEquals(Route.Reports, open("Reports"))
        assertEquals(Route.Subscriptions, open("Subscriptions"))
        assertEquals(Route.Contacts, open("Contacts"))
        assertEquals(Route.Outbox, open("Drafts & Outbox"))
        opened.clear()
        compose.onAllNodesWithText("All")[0].performClick()
        compose.waitForIdle()
        assertEquals("is:needs-reply -is:answered", (opened.single() as Route.Mailbox).filter.query)
        compose.onNodeWithText("No important unread mail").assertIsDisplayed()
    }

    @Test fun `the last of an odd number of tiles takes the whole row`() {
        show(OverviewUiState(stats = stats(risky = 1), overview = null, refreshing = false))
        val half = compose.onNodeWithText("Inbox unread").onTile()
        val full = compose.onNodeWithText("Risky unread").onTile()
        assertTrue("half $half full $full", full > half * 2)
    }

    @Test
    @Config(qualifiers = "w411dp-h600dp-xxhdpi")
    fun `a refresh that fails says so above the numbers`() {
        var state by mutableStateOf(
            OverviewUiState(stats = stats().copy(accounts = emptyList()), overview = overview(), refreshing = false),
        )
        compose.setContent {
            CompositionLocalProvider(LocalNavigator provides Navigator(NavBackStack().also { it.add(Route.Main) })) {
                DamailTheme { Scaffold { OverviewScreen(state, bottomInset = 0.dp, onRefresh = {}, onRetry = {}, onOpen = {}) } }
            }
        }
        compose.onNodeWithText("Retry").assertDoesNotExist()
        val before = compose.onNodeWithText("Inbox unread").getUnclippedBoundsInRoot().top
        state = state.copy(error = IllegalStateException("down"))
        // The list keeps its first row where it is when another one is put above it: the message would be behind the title.
        assertTrue(compose.onNodeWithText("Inbox unread").getUnclippedBoundsInRoot().top > before)
    }

    /** Width of the clickable tile a label belongs to (tiles merge their texts into one node). */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.onTile() = getUnclippedBoundsInRoot().width
}

package app.damail.android.feature.mail.list

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.Label
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.Recompositions
import app.damail.android.feature.mail.data.MailRepository
import app.damail.android.feature.mail.mailboxes.SyncActionsApi
import app.damail.android.feature.mail.threads
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavBackStack

private const val PAGE = 50
private const val ROWS = 130

/** An inbox of several pages in which every row has a mailbox, a category and a label to name. */
private class PagedMailApi : MailApi {
    /** Moves a counter and a sync time, as every live event does. */
    @Volatile var events = 0

    private val rows = threads(ROWS, unread = true).map {
        it.copy(
            accountIds = listOf(1),
            insight = InsightBrief(category = "work"),
            labels = listOf(LabelBrief(1, "Invoices")),
            hasAttachments = it.threadId == "t1",
        )
    }

    override suspend fun accounts() = listOf(
        AccountSummary(1, "Work", "work@example.com", inboxUnread = 4 + events, lastSyncAt = "2026-12-14T10:0$events:00.000Z"),
        AccountSummary(2, "Home", "home@example.com"),
    )

    override suspend fun folders() = listOf(Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox"))

    override suspend fun labels() = listOf(Label(1, "Invoices"))

    override suspend fun stats() = MailStats(inboxUnreadTotal = 4 + events)

    override suspend fun threads(
        view: String?,
        accountId: Long?,
        folderId: Long?,
        query: String?,
        cursor: String?,
        limit: Int?,
    ): ThreadPage {
        val from = cursor?.toInt() ?: 0
        return ThreadPage(rows.drop(from).take(PAGE), (from + PAGE).takeIf { it < ROWS }?.toString())
    }

    override suspend fun thread(threadId: String) = MailThread(threadId)

    override suspend fun categories() = listOf(MailCategory("work", "Work", color = "blue"))
}

/** How much of the list page runs again when a little of it changes (docs/spec/performance.md). Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xxhdpi")
class MailListRecompositionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = PagedMailApi()
    private lateinit var repo: MailRepository
    private lateinit var graph: AppGraph

    @Before fun setUp() {
        graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
        repo = MailRepository(api, SyncActionsApi(), JsonCache(FakeCacheDao(), DamailJson))
        graph.singleton(MailRepository::class) { repo }
        val navigator = Navigator(NavBackStack().also { it.add(Route.Main) })
        compose.setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides navigator) {
                DamailTheme { Scaffold { MailListScreen(MailFilter(), bottomInset = 0.dp, onBack = {}, vmKey = null) } }
            }
        }
        await("the first page") { count("Subject t1") == 1 }
        settle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "still waiting for $what" }
            compose.waitForIdle()
            Thread.sleep(20)
        }
    }

    /** Lets answers from other threads arrive and be drawn. */
    private fun settle() = repeat(10) {
        compose.waitForIdle()
        Thread.sleep(20)
    }

    private val visibleRows get() = (1..ROWS).count { count("Subject t$it") > 0 }

    @Test fun `counters and sync times leave the rows alone`() {
        val runs = Recompositions().during {
            api.events++
            runBlocking { repo.refreshNav() }
            await("the new counter") { compose.onAllNodesWithText("5 unread", substring = true).fetchSemanticsNodes().isNotEmpty() }
        }
        assertEquals("$runs", 0, runs["ThreadRow"])
    }

    @Test fun `selecting another row draws that row only`() {
        compose.onNodeWithText("Subject t3").performTouchInput { longClick() }
        await("multi-select") { count("1 selected") > 0 }
        settle()
        val runs = Recompositions().during {
            compose.onNodeWithText("Subject t2").performClick()
            await("the second row") { count("2 selected") > 0 }
        }
        assertEquals("$runs", 1, runs["ThreadRow"])
        assertEquals("its texts stay\n$runs", 0, runs["RowContent"])
    }

    @Test fun `the next page brings its rows and nothing else`() {
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(PAGE / 2 - 5)
        settle()
        val runs = Recompositions().during {
            list.performScrollToIndex(PAGE - 5)
            await("the second page") { count("Subject t${PAGE + 1}") > 0 }
            settle()
        }
        assertTrue("${runs["ThreadRow"]} runs for $visibleRows new rows\n$runs", runs["ThreadRow"] <= visibleRows + 2)
        assertEquals("the bars stay\n$runs", 0, runs["MailListScreen"] + runs["ListMenu"] + runs["ListToolbar"] + runs["AppTopBar"])
    }

    /**
     * The rows slide aside for the check circles. Every width in between would lay out all their texts again, so the width
     * changes once each way, and what is at the end edge does not move at all.
     */
    @Test fun `texts are laid out once when the circles slide in and once when they are gone`() {
        val before = subject()
        val end = attachment().positionInRoot.x
        compose.mainClock.autoAdvance = false
        listOf(hasText("Select"), hasContentDescription("Done")).forEach { button ->
            compose.onNode(button).performClick()
            val widths = mutableListOf(subject().size.width)
            val places = mutableSetOf<Float>()
            repeat(60) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                widths += subject().size.width
                places += subject().positionInRoot.x
                assertEquals("the icon at the end, after ${button.description}", end, attachment().positionInRoot.x, 1.5f)
            }
            assertTrue("slides after ${button.description}: $places", places.size > 5)
            assertEquals("widths after ${button.description}: ${widths.distinct()}", 1, widths.zipWithNext().count { (a, b) -> a != b })
        }
        assertEquals(before.size, subject().size)
        assertEquals(before.positionInRoot, subject().positionInRoot)
    }

    private fun subject(): SemanticsNode = compose.onNodeWithText("Subject t1", useUnmergedTree = true).fetchSemanticsNode()

    private fun attachment(): SemanticsNode = compose.onNodeWithContentDescription(
        compose.activity.getString(R.string.mail_flag_has_attachment),
        useUnmergedTree = true,
    ).fetchSemanticsNode()
}

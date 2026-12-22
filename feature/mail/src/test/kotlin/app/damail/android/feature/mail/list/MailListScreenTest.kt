package app.damail.android.feature.mail.list

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabIcon
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.CountPair
import app.damail.android.core.model.Folder
import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailBatchResult
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MailView
import app.damail.android.core.model.MarkReadRequest
import app.damail.android.core.model.MarkReadResult
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.SemanticSearchRequest
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.model.SyncResponse
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadBatchRequest
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.MailActionsApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.data.MailRepository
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
import java.util.concurrent.CopyOnWriteArrayList

private data class ThreadCall(val view: String?, val accountId: Long?, val folderId: Long?, val query: String?)

private class ScriptedMailApi : MailApi {
    val calls = CopyOnWriteArrayList<ThreadCall>()
    var categories = mapOf("marketing" to CountPair(1, 1))

    /** t1 to t4; t2 is a promotion. */
    @Volatile var rows = threads(4, unread = true).map { t ->
        t.copy(accountIds = listOf(1), insight = InsightBrief(category = if (t.threadId == "t2") "marketing" else "work"))
    }

    override suspend fun accounts() = listOf(AccountSummary(1, "Work", "work@example.com", inboxUnread = 4))

    override suspend fun folders() = listOf(
        Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox"),
        Folder(11, 1, "Projects", "Projects"),
        Folder(12, 1, "Trash", "Trash", specialUse = "\\Trash"),
        Folder(13, 1, "Junk", "Junk", specialUse = "\\Junk"),
    )

    override suspend fun labels() = emptyList<Label>()

    override suspend fun stats() = MailStats(inboxUnreadTotal = 4, categories = categories)

    override suspend fun threads(
        view: String?,
        accountId: Long?,
        folderId: Long?,
        query: String?,
        cursor: String?,
        limit: Int?,
    ): ThreadPage {
        calls += ThreadCall(view, accountId, folderId, query)
        return ThreadPage(
            rows.filter {
                query.orEmpty().startsWith("category:marketing").not() || it.insight?.category == "marketing"
            },
            null,
        )
    }

    override suspend fun thread(threadId: String) = MailThread(
        threadId,
        messages = listOf(
            MessageDetail(
                id = 7,
                threadId = threadId,
                accountId = 1,
                folder = "INBOX",
                folderSpecialUse = "\\Inbox",
                date = "2026-12-14T10:00:00.000Z",
            ),
        ),
    )

    override suspend fun categories() = listOf(MailCategory("work", "Work", color = "blue"), MailCategory("marketing", "Marketing"))
}

private class RecordingActionsApi(private val api: ScriptedMailApi) : MailActionsApi {
    val threads = CopyOnWriteArrayList<ThreadBatchRequest>()
    val messages = CopyOnWriteArrayList<MessageBatchRequest>()

    override suspend fun threadsBatch(body: ThreadBatchRequest): MailBatchResult {
        threads += body
        if (body.action in setOf(ThreadAction.Archive, ThreadAction.Trash, ThreadAction.Delete)) {
            api.rows = api.rows.filterNot { it.threadId in body.threadIds }
        }
        return MailBatchResult()
    }

    override suspend fun messagesBatch(body: MessageBatchRequest): MailBatchResult {
        messages += body
        return MailBatchResult()
    }

    override suspend fun markRead(body: MarkReadRequest) = MarkReadResult()

    override suspend fun semanticSearch(body: SemanticSearchRequest) = SemanticSearchResult()

    override suspend fun syncAll() = SyncResponse()

    override suspend fun syncAccount(accountId: Long) = SyncResponse()
}

/** The list page as the user meets it, with the real view model on a scripted API. Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
class MailListScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = ScriptedMailApi()
    private val actions = RecordingActionsApi(api)
    private lateinit var graph: AppGraph
    private lateinit var navigator: Navigator
    private val backStack = NavBackStack().also { it.add(Route.Main) }

    @Before fun setUp() {
        graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
        graph.singleton(MailRepository::class) { MailRepository(api, actions, JsonCache(FakeCacheDao(), DamailJson)) }
    }

    private fun show(filter: MailFilter = MailFilter(), setContent: (@Composable () -> Unit) -> Unit = compose::setContent) {
        navigator = Navigator(backStack)
        setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides remember { navigator }) {
                DamailTheme { Scaffold { MailListScreen(filter, bottomInset = 0.dp, onBack = {}, vmKey = null) } }
            }
        }
        waitFor(hasText("Subject t1"))
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /** View model and repository work on other threads: poll with idle passes in between. */
    private fun until(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "still waiting for $what; calls: ${api.calls}" }
            compose.waitForIdle()
            Thread.sleep(20)
        }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher) = until(matcher.description) { exists(matcher) }

    private fun waitForGone(matcher: SemanticsMatcher) = until("no ${matcher.description}") { !exists(matcher) }

    /** Drags the row of [thread] sideways by [fraction] of its width (negative: to the left) and lets go without speed. */
    private fun drag(thread: String, fraction: Float) {
        compose.onNodeWithText("Subject $thread").performTouchInput {
            val width = 411.dp.toPx()
            val start = Offset(if (fraction < 0) right - 1f else left + 1f, centerY)
            down(start)
            repeat(20) { moveBy(Offset(width * fraction / 20, 0f)) }
            rest()
            up()
        }
        compose.waitForIdle()
    }

    /** Time without movement, so that the release has no velocity. */
    private fun TouchInjectionScope.rest() = repeat(10) { move(delayMillis = 30) }

    private fun title(text: String) =
        hasText(text) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Heading)

    @Test fun `an inbox opens on primary and a tab shows its own mail`() {
        show()
        waitFor(hasContentDescription("Primary"))
        compose.onNodeWithContentDescription("Primary").assertIsSelected()
        waitForGone(hasText("Subject t2"))
        compose.onNodeWithContentDescription("Promotions").performClick()
        waitForGone(hasText("Subject t1"))
        waitFor(hasText("Subject t2"))
        compose.onNodeWithContentDescription("Promotions").assertIsSelected()
        assertTrue(api.calls.any { it == ThreadCall("inbox", null, null, "category:marketing") })
    }

    @Test fun `the menu switches between categories and one list`() {
        show()
        waitForGone(hasText("Subject t2"))
        compose.onNodeWithContentDescription("More").performClick()
        waitFor(hasText("List view"))
        compose.onNodeWithText("List view").performClick()
        waitFor(hasText("Subject t2"))
        waitForGone(hasContentDescription("Primary"))
        compose.onNodeWithContentDescription("More").performClick()
        waitFor(hasText("Categories"))
        compose.onNodeWithText("Categories").performClick()
        waitFor(hasContentDescription("Primary"))
        waitForGone(hasText("Subject t2"))
    }

    @Test fun `the menu leads to the page where the tabs are edited`() {
        show()
        waitFor(hasContentDescription("Promotions"))
        compose.onNodeWithContentDescription("More").performClick()
        waitFor(hasText("Edit categories…"))
        compose.onNodeWithText("Edit categories…").performClick()
        until("the page") { backStack.last() == Route.InboxTabs }
    }

    @Test fun `tabs changed on another page are there at once`() {
        show()
        waitFor(hasContentDescription("Promotions"))
        compose.onNodeWithContentDescription("Promotions").performClick()
        waitForGone(hasText("Subject t1"))
        val ads = InboxTabSpec("ads", "Ads", InboxTabIcon.Label, InboxTabColor.Orange, categories = setOf("marketing"))
        runBlocking { graph.settingsStore.setInboxTabs(listOf(ads)) }
        waitFor(hasContentDescription("Ads"))
        waitForGone(hasContentDescription("Promotions"))
        compose.onNodeWithContentDescription("Primary").assertIsSelected()
        waitFor(hasText("Subject t1"))
        waitForGone(hasText("Subject t2"))
        // The question before everything is marked names the user's tab.
        compose.onNodeWithContentDescription("Ads").performClick()
        waitFor(hasText("Subject t2"))
        waitForGone(hasText("Subject t1"))
        compose.onNodeWithContentDescription("More").performClick()
        waitFor(hasText("Mark all as read"))
        compose.onNodeWithText("Mark all as read").performClick()
        waitFor(hasText("Ads", substring = true) and hasText("read", substring = true))
    }

    @Test fun `the filter button shows unread mail only and replaces the search field`() {
        show(MailFilter(view = null, accountId = 1))
        compose.onNodeWithText("Search").assertExists()
        compose.onNodeWithContentDescription("Unread only").performClick()
        waitFor(hasText("Filtered by:"))
        assertTrue(compose.onAllNodesWithText("Search").fetchSemanticsNodes().isEmpty())
        // The mailbox's inbox, not all its folders.
        until("the unread query") { api.calls.any { it == ThreadCall("inbox", 1, null, "is:unread") } }
        compose.onNodeWithContentDescription("Unread only").performClick()
        waitFor(hasText("Search"))
    }

    @Test fun `search and compose open from the toolbar`() {
        val filter = MailFilter(view = null, accountId = 1, title = "Work")
        show(filter)
        compose.onNodeWithText("Search").performClick()
        assertEquals(Route.Search(filter.copy(title = null)), backStack.last())
        compose.onNodeWithContentDescription("Compose").performClick()
        assertEquals(Route.Compose(), backStack.last())
    }

    @Test fun `opening a row leaves the order of the list for the reader`() {
        show()
        waitForGone(hasText("Subject t2"))
        compose.onNodeWithText("Subject t3").performClick()
        assertEquals(Route.Thread("t3"), backStack.last())
        assertEquals(listOf("t1", "t3", "t4"), navigator.threadOrder)
    }

    @Test fun `select, select all, mark and leave`() {
        show()
        waitForGone(hasText("Subject t2"))
        compose.onNodeWithText("Select").performClick()
        waitFor(title("0 selected"))
        compose.onNodeWithContentDescription("Archive").assertIsNotEnabled()
        compose.onNodeWithText("Subject t1").performClick()
        waitFor(title("1 selected"))
        assertEquals(Route.Main, backStack.last()) // toggled, not opened
        compose.onNodeWithText("Select all").performClick()
        waitFor(title("3 selected"))
        compose.onNodeWithText("Deselect all").performClick()
        waitFor(title("0 selected"))
        compose.onNodeWithText("Subject t4").performClick()
        waitFor(title("1 selected"))
        compose.onNodeWithContentDescription("Archive").assertIsEnabled()
        compose.onNodeWithContentDescription("Mark").performClick()
        waitFor(hasText("Mark as read"))
        listOf("Flag", "Move to Junk").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Mark as read").performClick()
        until("the request") { actions.threads.isNotEmpty() }
        assertEquals(ThreadBatchRequest(listOf("t4"), ThreadAction.Read), actions.threads.single())
        waitFor(title("Inbox"))
    }

    @Test fun `a long press starts multi-select and back leaves it`() {
        show()
        compose.onNodeWithText("Subject t1").performTouchInput { longClick() }
        waitFor(title("1 selected"))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor(title("Inbox"))
        compose.onNodeWithText("Subject t1").performTouchInput { longClick() }
        waitFor(title("1 selected"))
        compose.onNodeWithContentDescription("Done").performClick()
        waitFor(title("Inbox"))
    }

    @Test fun `a short swipe stops at the buttons, a tap elsewhere closes them`() {
        show()
        drag("t1", -0.4f)
        listOf("More", "Flag", "Archive").forEach { waitFor(hasText(it)) }
        assertTrue(actions.threads.isEmpty())
        compose.onNodeWithText("Subject t3").performClick()
        waitForGone(hasText("Archive"))
        assertEquals(Route.Main, backStack.last()) // that tap only closed the row
        drag("t1", -0.4f)
        waitFor(hasText("Flag"))
        compose.onNodeWithText("Flag").performTouchInput { click(Offset(centerX, centerY - 30.dp.toPx())) }
        until("the request") { actions.threads.isNotEmpty() }
        assertEquals(ThreadBatchRequest(listOf("t1"), ThreadAction.Star), actions.threads.single())
        waitForGone(hasText("Archive"))
    }

    @Test fun `swiping another row closes the first one`() {
        show()
        drag("t1", -0.4f)
        waitFor(hasText("Archive"))
        drag("t3", -0.4f)
        until("one open row") { compose.onAllNodesWithText("Archive").fetchSemanticsNodes().size == 1 }
    }

    @Test fun `a long swipe runs the outermost action`() {
        show()
        drag("t1", -0.75f)
        waitForGone(hasText("Subject t1"))
        until("the request") { actions.threads.isNotEmpty() }
        assertEquals(ThreadBatchRequest(listOf("t1"), ThreadAction.Archive), actions.threads.single())
        drag("t3", 0.75f)
        until("the second request") { actions.threads.size == 2 }
        assertEquals(ThreadBatchRequest(listOf("t3"), ThreadAction.Read), actions.threads.last())
        compose.onNodeWithText("Subject t3").assertExists()
    }

    @Test fun `trash cannot be swiped away and asks before deleting for good`() {
        show(MailFilter(view = null, folderId = 12))
        drag("t1", -0.75f)
        waitFor(hasText("Flag"))
        assertTrue(actions.threads.isEmpty())
        assertTrue(compose.onAllNodesWithText("Delete").fetchSemanticsNodes().isEmpty())
        tapSwipeButton("More")
        waitFor(hasText("Reply all"))
        compose.onNodeWithText("Delete").performClick()
        waitFor(title("Permanently delete this email?"))
        compose.onNodeWithText("This cannot be undone.").assertExists()
        assertNothingSent()
        compose.onNodeWithText("Delete forever").performClick()
        until("the request") { actions.threads.isNotEmpty() }
        assertEquals(ThreadBatchRequest(listOf("t1"), ThreadAction.Delete), actions.threads.single())
    }

    // ---- what asks first (docs/spec/ui.md): every way to it, and that nothing happens before the answer ----

    private fun assertNothingSent() {
        compose.waitForIdle()
        assertTrue("sent: ${actions.threads} ${actions.messages}", actions.threads.isEmpty() && actions.messages.isEmpty())
    }

    /** A round button behind a row; its label is what the tests find. */
    private fun tapSwipeButton(label: String) =
        compose.onNodeWithText(label).performTouchInput { click(Offset(centerX, centerY - 30.dp.toPx())) }

    /** Opens the actions of [thread] with "More" behind its row. */
    private fun openActions(thread: String) {
        drag(thread, -0.4f)
        waitFor(hasText("More"))
        tapSwipeButton("More")
        waitFor(hasText("Reply all"))
    }

    /**
     * [act] leads to the question [question] and does nothing yet. "Cancel" leaves the list as it was, and after the same
     * again [button] goes through with it.
     */
    private fun asks(question: String, button: String, act: () -> Unit) {
        act()
        waitFor(title(question))
        assertNothingSent()
        compose.onNodeWithText("Cancel").performClick()
        waitForGone(title(question))
        assertNothingSent()
        compose.onNodeWithText("Subject t1").assertExists()
        act()
        waitFor(title(question))
        compose.onNodeWithText(button).performClick()
        waitForGone(hasText("Subject t1"))
    }

    private val sent = MailFilter(view = MailView.Sent)

    private fun assertSent(vararg threads: String, action: ThreadAction) {
        until("the request") { actions.threads.isNotEmpty() }
        assertEquals(ThreadBatchRequest(threads.toList(), action), actions.threads.single())
    }

    @Test fun `deleting the selection asks, and cancel keeps it selected`() {
        show(sent)
        compose.onNodeWithText("Subject t1").performTouchInput { longClick() }
        compose.onNodeWithText("Subject t3").performClick()
        waitFor(title("2 selected"))
        asks("Delete 2 emails?", "Delete") {
            waitFor(title("2 selected"))
            compose.onNodeWithContentDescription("Delete").performClick()
        }
        assertSent("t1", "t3", action = ThreadAction.Trash)
        waitFor(title("Sent"))
    }

    @Test fun `junk in the menu of the selection asks`() {
        show(sent)
        compose.onNodeWithText("Subject t1").performTouchInput { longClick() }
        asks("Move this email to Junk?", "Move to Junk") {
            waitFor(title("1 selected"))
            compose.onNodeWithContentDescription("Mark").performClick()
            waitFor(hasText("Move to Junk"))
            compose.onNodeWithText("Move to Junk").performClick()
        }
        until("the request") { actions.messages.isNotEmpty() }
        assertEquals(MessageBatchRequest(listOf(7), "junk"), actions.messages.single())
    }

    @Test fun `delete in the actions of a row asks`() {
        show()
        asks("Delete this email?", "Delete") {
            openActions("t1")
            compose.onNodeWithText("Delete").performClick()
            waitForGone(hasText("Reply all"))
        }
        assertSent("t1", action = ThreadAction.Trash)
    }

    @Test fun `junk in the actions of a row asks`() {
        show()
        asks("Move this email to Junk?", "Move to Junk") {
            openActions("t1")
            compose.onNodeWithText("Move to Junk").performClick()
            waitForGone(hasText("Reply all"))
        }
        until("the request") { actions.messages.isNotEmpty() }
    }

    @Test fun `moving a row to trash asks`() {
        show()
        asks("Delete this email?", "Delete") {
            openActions("t1")
            compose.onNodeWithText("Move to mailbox…").performClick()
            waitFor(hasText("Trash"))
            compose.onNodeWithText("Trash").performClick()
        }
        until("the request") { actions.messages.isNotEmpty() }
        assertEquals(MessageBatchRequest(listOf(7), "move", 12), actions.messages.single())
    }

    @Test fun `moving the selection to junk asks`() {
        show(sent)
        compose.onNodeWithText("Subject t1").performTouchInput { longClick() }
        asks("Move this email to Junk?", "Move to Junk") {
            waitFor(title("1 selected"))
            compose.onNodeWithContentDescription("Move to mailbox…").performClick()
            waitFor(hasText("Junk"))
            compose.onNodeWithText("Junk").performClick()
        }
        until("the request") { actions.messages.isNotEmpty() }
        assertEquals(MessageBatchRequest(listOf(7), "move", 13), actions.messages.single())
    }

    @Test fun `a full swipe that deletes brings the row back and asks`() {
        show(sent)
        fun place() = compose.onNodeWithText("Subject t1").fetchSemanticsNode().positionInRoot
        val before = place()
        asks("Delete this email?", "Delete") {
            drag("t1", -0.75f)
            assertEquals("back in its place", before, place())
            assertTrue("nothing left of the buttons", !exists(hasText("Flag")))
        }
        assertSent("t1", action = ThreadAction.Trash)
    }

    @Test fun `the red button behind a row asks`() {
        show(sent)
        asks("Delete this email?", "Delete") {
            drag("t1", -0.4f)
            waitFor(hasText("Delete"))
            tapSwipeButton("Delete")
        }
        assertSent("t1", action = ThreadAction.Trash)
    }

    @Test fun `delete asks a screen reader too`() {
        show(sent)
        asks("Delete this email?", "Delete") {
            val node = compose.onNode(
                hasText("Subject t1") and SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions),
            ).fetchSemanticsNode()
            compose.runOnUiThread { node.config[SemanticsActions.CustomActions].single { it.label == "Delete" }.action() }
        }
        assertSent("t1", action = ThreadAction.Trash)
    }

    @Test fun `the question outlives a new activity`() {
        val restoration = StateRestorationTester(compose)
        show(sent, restoration::setContent)
        compose.onNodeWithText("Subject t1").performTouchInput { longClick() }
        compose.onNodeWithText("Subject t3").performClick()
        waitFor(title("2 selected"))
        compose.onNodeWithContentDescription("Delete").performClick()
        waitFor(title("Delete 2 emails?"))
        restoration.emulateSavedInstanceStateRestore()
        waitFor(title("Delete 2 emails?"))
        compose.onNodeWithText("Delete").performClick()
        assertSent("t1", "t3", action = ThreadAction.Trash)
    }

    @Test fun `the question keeps its words while it closes`() {
        show(sent)
        compose.onNodeWithText("Subject t1").performTouchInput { longClick() }
        compose.onNodeWithText("Subject t3").performClick()
        waitFor(title("2 selected"))
        compose.onNodeWithContentDescription("Delete").performClick()
        waitFor(title("Delete 2 emails?"))
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Delete").performClick()
        var frames = 0
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            // The dialog is there as long as its cancel button is.
            if (exists(hasText("Cancel"))) {
                frames++
                assertTrue("after $it frames", exists(title("Delete 2 emails?")))
            }
        }
        assertTrue("it closed in $frames frames", frames in 5..30)
        compose.mainClock.autoAdvance = true
        assertSent("t1", "t3", action = ThreadAction.Trash)
    }

    @Test fun `more opens the actions of a row, and move lists the folders of its mailbox`() {
        show()
        drag("t1", -0.4f)
        waitFor(hasText("More"))
        compose.onNodeWithText("More").performTouchInput { click(Offset(centerX, centerY - 30.dp.toPx())) }
        waitFor(hasText("Reply all"))
        listOf("Reply", "Forward", "Mark as read", "Move to mailbox…", "Move to Junk").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Move to mailbox…").performClick()
        waitFor(hasText("Projects"))
        compose.onNodeWithText("Projects").performClick()
        until("the move") { actions.messages.isNotEmpty() }
        assertEquals(MessageBatchRequest(listOf(7), "move", 11), actions.messages.single())
    }

    @Test fun `screen readers get the swipe actions`() {
        show()
        val node = compose.onNode(
            hasText("Subject t1") and SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions),
        ).fetchSemanticsNode()
        assertEquals(listOf("Archive", "Read", "Flag", "More"), node.config[SemanticsActions.CustomActions].map { it.label })
        assertTrue(compose.onAllNodesWithContentDescription("Unread").fetchSemanticsNodes().isNotEmpty())
    }
}

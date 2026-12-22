package app.damail.android.feature.mail.search

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailBatchResult
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MailView
import app.damail.android.core.model.MarkReadRequest
import app.damail.android.core.model.MarkReadResult
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.SemanticItem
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
import kotlinx.coroutines.CompletableDeferred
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

private data class SearchCall(val view: String?, val query: String?)

private class SearchMailApi : MailApi {
    val calls = CopyOnWriteArrayList<SearchCall>()

    override suspend fun accounts() = listOf(AccountSummary(1, "Work", "work@example.com"))

    @Volatile var folders = emptyList<Folder>()

    override suspend fun folders() = folders

    override suspend fun labels() = emptyList<Label>()

    override suspend fun stats() = MailStats()

    override suspend fun threads(
        view: String?,
        accountId: Long?,
        folderId: Long?,
        query: String?,
        cursor: String?,
        limit: Int?,
    ): ThreadPage {
        calls += SearchCall(view, query)
        return ThreadPage(threads(3), null)
    }

    override suspend fun thread(threadId: String) = MailThread(threadId)

    override suspend fun categories() = listOf(MailCategory("work", "Work", color = "blue"))
}

private class SearchActionsApi : MailActionsApi {
    var aiFails = false
    val batches = CopyOnWriteArrayList<ThreadBatchRequest>()

    override suspend fun threadsBatch(body: ThreadBatchRequest): MailBatchResult {
        batches += body
        return MailBatchResult()
    }

    override suspend fun messagesBatch(body: MessageBatchRequest) = MailBatchResult()

    override suspend fun markRead(body: MarkReadRequest) = MarkReadResult()

    override suspend fun semanticSearch(body: SemanticSearchRequest): SemanticSearchResult {
        if (aiFails) error("model unavailable")
        return SemanticSearchResult(
            intent = "Mail about ${body.q}",
            filters = "category:finance",
            items = listOf(SemanticItem(7, "t7", subject = "AI hit", fromName = "Example Bank", reason = "It is a bill")),
        )
    }

    override suspend fun syncAll() = SyncResponse()

    override suspend fun syncAccount(accountId: Long) = SyncResponse()
}

/** A cache whose search history can be made to take a while: until [historyRead] is completed. */
private class SlowHistoryDao(private val dao: CacheDao = FakeCacheDao()) : CacheDao by dao {
    @Volatile var historyRead: CompletableDeferred<Unit>? = null

    override suspend fun get(key: String): CacheEntry? {
        if (key == "search:history") historyRead?.await()
        return dao.get(key)
    }
}

/** The search page on a scripted API: field at the bottom, suggestions, results, conditions, scope and AI search. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class SearchScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = SearchMailApi()
    private val actions = SearchActionsApi()
    private val dao = SlowHistoryDao()
    private val repo = MailRepository(api, actions, JsonCache(dao, DamailJson))
    private lateinit var graph: AppGraph
    private lateinit var backStack: NavBackStack
    private lateinit var navigator: Navigator

    @Before fun setUp() {
        graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
        graph.singleton(MailRepository::class) { repo }
    }

    private fun show(scope: MailFilter = MailFilter()) = compose.setContent {
        backStack = remember { NavBackStack().also { it.addAll(listOf(Route.Main, Route.Search(scope))) } }
        navigator = remember { Navigator(backStack) }
        CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides navigator) {
            DamailTheme { Scaffold { SearchScreen(scope) } }
        }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** The view model works on the main looper: let it run between looks at the recorded calls. */
    private fun waitForCall(call: SearchCall) = compose.waitUntil(10_000) {
        compose.waitForIdle()
        api.calls.last() == call
    }

    private fun field() = compose.onNode(hasSetTextAction())

    private fun search(text: String) {
        field().performTextInput(text)
        field().performImeAction()
        waitForText("Subject t1")
    }

    @Test fun `the page opens with the field focused at the bottom and suggestions above it`() {
        show()
        field().assertIsFocused()
        compose.onNodeWithText("Unread").assertExists()
        val page = compose.onRoot().getBoundsInRoot()
        val bounds = compose.onNodeWithContentDescription("Close search").getBoundsInRoot()
        assertTrue("close button ends at ${bounds.bottom} of ${page.height}", page.bottom - bounds.bottom < 60.dp)
        assertEquals(48.dp.value, bounds.height.value, 0.5f)
    }

    /** The history is read from the database after the page is there; a list keeps its first row where it is (docs/mistakes.md). */
    @Test
    @Config(qualifiers = "w411dp-h500dp-xxhdpi")
    fun `recent searches that arrive late are in sight`() {
        runBlocking { repo.pushHistory("invoice") }
        val read = CompletableDeferred<Unit>()
        dao.historyRead = read
        show()
        repeat(5) {
            compose.waitForIdle()
            Thread.sleep(20)
        }
        read.complete(Unit)
        repeat(5) {
            compose.waitForIdle()
            Thread.sleep(20)
        }
        compose.onNodeWithText("Recent searches").assertIsDisplayed()
        compose.onNodeWithText("invoice").assertIsDisplayed()
    }

    @Test fun `the round button closes the page`() {
        show()
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Any>(Route.Main), backStack.toList())
    }

    @Test fun `a condition above the field is dropped by a tap and the rest searched again`() {
        show()
        search("is:unread invoice")
        assertEquals("is:unread invoice", api.calls.last().query)
        compose.onNodeWithContentDescription("Remove is:unread").performClick()
        waitForCall(SearchCall("inbox", "invoice"))
        compose.onAllNodesWithContentDescription("Remove is:unread").assertCountEquals(0)
    }

    @Test fun `the scope switches between the list the search came from and all mail`() {
        show(MailFilter(view = MailView.Inbox))
        compose.onAllNodesWithText("All Mailboxes").assertCountEquals(0)
        search("invoice")
        assertEquals(SearchCall("inbox", "invoice"), api.calls.last())
        compose.onNodeWithText("Inbox").assertIsSelected()
        compose.onNodeWithText("All Mailboxes").performClick()
        waitForCall(SearchCall("all", "invoice"))
        compose.onNodeWithText("All Mailboxes").assertIsSelected()
        compose.onNodeWithText("Inbox").performClick()
        waitForCall(SearchCall("inbox", "invoice"))
    }

    @Test fun `somebody's mail opens with its results instead of the suggestions`() {
        show(MailFilter(view = MailView.All, query = "from:alice@example.com"))
        waitForText("Subject t1")
        assertEquals(SearchCall("all", "from:alice@example.com"), api.calls.last())
        compose.onNodeWithContentDescription("Remove from:alice@example.com").assertExists()
        compose.onAllNodesWithText("All Mailboxes").assertCountEquals(0)
    }

    @Test fun `back returns from the suggestions to the results before it leaves the page`() {
        show()
        search("invoice")
        field().performClick()
        field().performTextInput(" more")
        compose.onAllNodesWithText("Subject t1").assertCountEquals(0)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitForText("Subject t1")
        compose.onNode(hasSetTextAction()).assertExists()
        compose.onAllNodesWithText("invoice").onFirst().assertExists()
        assertEquals(2, backStack.size)
    }

    @Test fun `a long press selects and the cancel button at the top ends it`() {
        show()
        search("invoice")
        compose.onNodeWithText("Subject t2").performTouchInput { longClick() }
        waitForText("1 selected")
        compose.onAllNodesWithContentDescription("Close search").assertCountEquals(0)
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("1 selected").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Close search").assertExists()
    }

    @Test fun `opening a result hands the order of the results to the reader`() {
        show()
        search("invoice")
        compose.onNodeWithText("Subject t2").performClick()
        compose.waitForIdle()
        assertEquals(Route.Thread("t2"), backStack.last())
        assertEquals(listOf("t1", "t2", "t3"), navigator.threadOrder)
    }

    @Test fun `selected results can be moved`() {
        show()
        search("invoice")
        compose.onNodeWithText("Subject t2").performTouchInput { longClick() }
        waitForText("1 selected")
        compose.onNodeWithContentDescription("Move to mailbox…").performClick()
        waitForText("Archive")
        compose.onNodeWithText("Archive").performClick()
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            actions.batches.isNotEmpty()
        }
        assertEquals(listOf("t2"), actions.batches.single().threadIds)
        assertEquals(ThreadAction.Archive, actions.batches.single().action)
    }

    // ---- what asks first (docs/spec/ui.md) ----

    private fun waitForNoText(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    /**
     * [act] leads to the question [question] and does nothing yet. "Cancel" leaves the results as they were, and after the
     * same again [button] sends [action] for [threads].
     */
    private fun asks(question: String, button: String, action: ThreadAction, threads: List<String>, act: () -> Unit) {
        act()
        waitForText(question)
        compose.onNodeWithText("Cancel").performClick()
        waitForNoText(question)
        assertTrue("sent: ${actions.batches}", actions.batches.isEmpty())
        compose.onNodeWithText("Subject t2").assertExists()
        act()
        waitForText(question)
        assertTrue("sent: ${actions.batches}", actions.batches.isEmpty())
        compose.onNodeWithText(button).performClick()
        waitForNoText("Subject t2")
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            actions.batches.isNotEmpty()
        }
        assertEquals(ThreadBatchRequest(threads, action), actions.batches.single())
    }

    @Test fun `deleting selected results asks, and cancel keeps them selected`() {
        show()
        search("invoice")
        compose.onNodeWithText("Subject t2").performTouchInput { longClick() }
        compose.onNodeWithText("Subject t3").performClick()
        asks("Delete 2 emails?", "Delete", ThreadAction.Trash, listOf("t2", "t3")) {
            waitForText("2 selected")
            compose.onNodeWithContentDescription("Delete").performClick()
        }
    }

    @Test fun `moving selected results to trash asks`() {
        show()
        search("invoice")
        compose.onNodeWithText("Subject t2").performTouchInput { longClick() }
        asks("Delete this email?", "Delete", ThreadAction.Trash, listOf("t2")) {
            waitForText("1 selected")
            compose.onNodeWithContentDescription("Move to mailbox…").performClick()
            waitForText("Trash")
            compose.onNodeWithText("Trash").performClick()
        }
    }

    @Test fun `results of a search in the trash are deleted for good only after a question`() {
        api.folders = listOf(Folder(12, 1, "Trash", "Trash", specialUse = "\\Trash"))
        show(MailFilter(view = null, folderId = 12))
        search("invoice")
        compose.onNodeWithText("Subject t2").performTouchInput { longClick() }
        asks("Permanently delete this email?", "Delete forever", ThreadAction.Delete, listOf("t2")) {
            waitForText("1 selected")
            compose.onNodeWithContentDescription("Delete forever").performClick()
        }
    }

    @Test fun `swiping a result away asks where that deletes it`() {
        show(MailFilter(view = MailView.Sent))
        search("invoice")
        asks("Delete this email?", "Delete", ThreadAction.Trash, listOf("t2")) {
            compose.onNodeWithText("Subject t2").performTouchInput {
                val width = 411.dp.toPx()
                down(Offset(right - 1f, centerY))
                repeat(20) { moveBy(Offset(-width * 0.75f / 20, 0f)) }
                repeat(10) { move(delayMillis = 30) }
                up()
            }
        }
    }

    @Test fun `clearing the recent searches asks, removing one does not`() {
        runBlocking {
            repo.pushHistory("invoice")
            repo.pushHistory("meeting")
            repo.pushHistory("ticket")
        }
        show()
        waitForText("ticket")
        compose.onNodeWithText("ticket").performTouchInput { longClick() }
        waitForNoText("ticket")
        compose.onNodeWithContentDescription("Clear history").performClick()
        waitForText("Clear all recent searches?")
        compose.onNodeWithText("Cancel").performClick()
        waitForNoText("Clear all recent searches?")
        compose.onNodeWithText("invoice").assertExists()
        compose.onNodeWithContentDescription("Clear history").performClick()
        waitForText("Clear all recent searches?")
        compose.onNode(hasText("Clear") and !hasContentDescription("Clear history")).performClick()
        waitForNoText("Recent searches")
        compose.onAllNodesWithText("invoice").assertCountEquals(0)
        assertEquals(emptyList<String>(), runBlocking { repo.searchHistory() })
    }

    @Test fun `the sparkle runs the AI search and its last row goes on with a normal one`() {
        show()
        field().performTextInput("bills from last month")
        compose.onNodeWithContentDescription("AI search").performClick()
        waitForText("AI hit")
        compose.onNodeWithText("Mail about bills from last month").assertExists()
        compose.onNodeWithText("It is a bill").assertExists()
        compose.onNodeWithText("category:finance").assertExists()
        assertTrue(api.calls.isEmpty())
        compose.onNodeWithText("Use normal search instead").performClick()
        waitForText("Subject t1")
        assertEquals("bills from last month", api.calls.last().query)
    }

    @Test fun `a failed AI search can be retried`() {
        actions.aiFails = true
        show()
        field().performTextInput("bills")
        compose.onNodeWithContentDescription("AI search").performClick()
        waitForText("Retry")
        actions.aiFails = false
        compose.onNodeWithText("Retry").performClick()
        waitForText("AI hit")
    }
}

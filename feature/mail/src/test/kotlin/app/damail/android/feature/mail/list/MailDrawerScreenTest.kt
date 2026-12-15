package app.damail.android.feature.mail.list

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailBatchResult
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MarkReadRequest
import app.damail.android.core.model.MarkReadResult
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.SemanticSearchRequest
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.model.SyncResponse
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

    override suspend fun accounts() = listOf(
        AccountSummary(1, "Work", "work@example.com", inboxUnread = 4),
        AccountSummary(2, "Home", "home@example.com"),
    )

    override suspend fun folders() = listOf(
        Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox"),
        Folder(11, 1, "Projects", "Projects", unreadCount = 2, localCount = 5),
        Folder(20, 2, "INBOX", "INBOX", specialUse = "\\Inbox"),
    )

    override suspend fun labels() = listOf(Label(1, "Invoices", color = "blue", pinned = true, total = 3, unread = 1))

    override suspend fun stats() = MailStats(inboxUnreadTotal = 4, starredTotal = 2)

    override suspend fun threads(
        view: String?,
        accountId: Long?,
        folderId: Long?,
        query: String?,
        cursor: String?,
        limit: Int?,
    ): ThreadPage {
        calls += ThreadCall(view, accountId, folderId, query)
        return ThreadPage(threads(3), null)
    }

    override suspend fun thread(threadId: String) = MailThread(threadId)

    override suspend fun categories() = listOf(MailCategory("work", "Work", color = "blue"))
}

private class QuietActionsApi : MailActionsApi {
    override suspend fun threadsBatch(body: ThreadBatchRequest) = MailBatchResult()

    override suspend fun messagesBatch(body: MessageBatchRequest) = MailBatchResult()

    override suspend fun markRead(body: MarkReadRequest) = MarkReadResult()

    override suspend fun semanticSearch(body: SemanticSearchRequest) = SemanticSearchResult()

    override suspend fun syncAll() = SyncResponse()

    override suspend fun syncAccount(accountId: Long) = SyncResponse()
}

/**
 * The mail tab as the user meets it: a menu button on the top bar opens the drawer, a row applies its list and
 * closes the drawer. Uses the real screen and view model on a scripted API (the repository is registered in the
 * graph beforehand). Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class MailDrawerScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = ScriptedMailApi()
    private lateinit var graph: AppGraph

    @Before fun setUp() {
        graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
        graph.singleton(MailRepository::class) { MailRepository(api, QuietActionsApi(), JsonCache(FakeCacheDao(), DamailJson)) }
    }

    private fun show(filter: MailFilter, onBack: (() -> Unit)?, vmKey: String?) = compose.setContent {
        val backStack = remember { NavBackStack().also { it.add(Route.Main) } }
        CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides Navigator(backStack)) {
            DamailTheme { Scaffold { MailListScreen(filter, bottomInset = 0.dp, onBack = onBack, vmKey = vmKey) } }
        }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForGone(text: String) =
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    /** The view model works on the main looper: let it run between looks at the recorded calls. */
    private fun waitForCall(match: (ThreadCall) -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (api.calls.none(match)) {
            check(System.currentTimeMillis() < end) { "no matching call: ${api.calls}" }
            compose.waitForIdle()
            Thread.sleep(20)
        }
    }

    private fun openDrawer() {
        waitForText("Subject t1")
        compose.onNodeWithContentDescription("Menu").performClick()
        waitForText("Starred")
        // Let the panel settle: a tap lands where the node is when it is injected.
        compose.waitForIdle()
    }

    /** The drawer's own list; the thread list behind it scrolls too. */
    private fun drawerList() = compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Starred")))

    @Test fun `the tab root has a menu button instead of the filter button`() {
        show(MailFilter(), onBack = null, vmKey = "tab")
        waitForText("Subject t1")
        compose.onNodeWithContentDescription("Menu").assertExists()
        compose.onNodeWithContentDescription("Search").assertExists()
        assertTrue(compose.onAllNodesWithContentDescription("Views").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `a pushed mailbox page keeps its back button and has no drawer`() {
        show(MailFilter(view = null, accountId = 1), onBack = {}, vmKey = null)
        waitForText("Subject t1")
        compose.onNodeWithContentDescription("Back").assertExists()
        assertTrue(compose.onAllNodesWithContentDescription("Menu").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `the menu button opens the drawer and a row applies its list and closes it`() {
        show(MailFilter(), onBack = null, vmKey = "tab")
        openDrawer()
        compose.onNodeWithText("Invoices").assertExists()
        compose.onNodeWithText("Invoices").performClick()
        waitForCall { it.query == "label:Invoices" }
        waitForGone("Starred")
        assertEquals(ThreadCall("all", null, null, "label:Invoices"), api.calls.last())
    }

    @Test fun `picking a mailbox scopes the list to it`() {
        show(MailFilter(), onBack = null, vmKey = "tab")
        openDrawer()
        drawerList().performScrollToNode(hasText("Home"))
        compose.onNodeWithText("Home").performClick()
        waitForCall { it.accountId == 2L }
        waitForGone("Starred")
        assertEquals(ThreadCall(null, 2, null, null), api.calls.last())
    }

    @Test fun `the system back gesture closes the drawer`() {
        show(MailFilter(), onBack = null, vmKey = "tab")
        openDrawer()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitForGone("Starred")
        compose.onNodeWithContentDescription("Menu").assertExists()
    }
}

package app.damail.android.feature.reader

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.Session
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.MailThread
import app.damail.android.core.network.DamailJson
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The whole screen on the real network and cache stack against MockWebServer: it must load, show the
 * messages, mark them read, and its bars must act and lead where they say. (A WebView cannot render under Robolectric.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThreadScreenSmokeTest {
    private companion object {
        const val TIMEOUT = 15_000L
        val ACTION = Regex(""""action":"(\w+)"""")
        val IDS = Regex(""""ids":\[([\d,]*)]""")
        const val FOLDERS =
            """[{"id":1,"accountId":1,"path":"INBOX","name":"INBOX","specialUse":"\\Inbox"},""" +
                """{"id":2,"accountId":1,"path":"Work","name":"Work"},""" +
                """{"id":3,"accountId":1,"path":"Trash","name":"Trash","specialUse":"\\Trash"}]"""
    }

    @get:Rule val compose = createComposeRule()
    private val restoring = StateRestorationTester(compose)
    private val server = MockWebServer()
    private val requests = mutableListOf<String>()

    /** Batch actions with the messages they were for. */
    private val actions = mutableListOf<Pair<String, String>>()

    /** Threads are answered once this is open. */
    private val answer = CountDownLatch(1)

    @Before fun setUp() {
        val body = DamailJson.encodeToString(
            MailThread.serializer(),
            thread(message(1, html = null), message(2, seen = false, html = null)),
        )
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val content = request.body?.utf8().orEmpty()
                    synchronized(requests) {
                        requests += "${request.method} ${request.url.encodedPath}"
                        ACTION.find(content)?.let { actions += it.groupValues[1] to IDS.find(content)?.groupValues?.get(1).orEmpty() }
                    }
                    if (request.url.encodedPath.startsWith("/api/v1/threads/")) answer.await(TIMEOUT, TimeUnit.MILLISECONDS)
                    val json = when {
                        request.url.encodedPath.startsWith("/api/v1/threads/") -> body
                        request.url.encodedPath == "/api/v1/folders" -> FOLDERS
                        else -> """{"updated":1}"""
                    }
                    return MockResponse.Builder().addHeader("Content-Type", "application/json").body(json).build()
                }
            }
        server.start()
    }

    @After fun tearDown() = server.close()

    private fun show(order: List<String> = emptyList()): Navigator {
        answer.countDown()
        val navigator = open(order)
        compose.waitUntil(timeoutMillis = TIMEOUT) { compose.onAllNodesWithText("Subject").fetchSemanticsNodes().isNotEmpty() }
        return navigator
    }

    private fun open(order: List<String> = emptyList()): Navigator {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val graph = AppGraph(context, isDebug = false, versionName = "test")
        runBlocking { graph.sessionStore.save(Session(server.url("/").toString(), 1, "tester")) }
        val navigator = Navigator(NavBackStack().also { it.add(Route.Main) })
        navigator.push(Route.Thread("t1"))
        navigator.threadOrder = order
        restoring.setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides navigator) {
                DamailTheme { ThreadScreen(Route.Thread("t1")) }
            }
        }
        return navigator
    }

    /** Everything the page did to mail, except that opening it marks it as read. */
    private fun done() = synchronized(requests) { actions.filter { it.first != "read" } }

    private fun openPanel() {
        compose.onNodeWithContentDescription("Reply").performClick()
        waitForText("Forward")
    }

    private fun assertAsks(title: String) {
        waitForText(title)
        compose.waitForIdle()
        assertEquals("nothing happens before the answer", emptyList<Pair<String, String>>(), done())
    }

    private fun requested(path: String) = synchronized(requests) { path in requests }

    private fun waitForText(text: String) =
        compose.waitUntil(timeoutMillis = TIMEOUT) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** For state outside the composition: a click only takes effect while the main queue runs, which `waitUntil` alone never lets it. */
    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "still waiting for: $what" }
            compose.waitForIdle()
            Thread.sleep(20)
        }
    }

    @Test fun `a conversation shows its subject once, the count in the bar, and reads the unread message`() {
        show()
        compose.onAllNodesWithText("Subject").assertCountEquals(1)
        compose.onNodeWithText("2 messages").assertExists()
        // Newest open, the older one folded to a line of its text.
        compose.onNodeWithText("text 1").assertExists()
        await("mark as read") { requested("POST /api/v1/messages/batch") }
        assertTrue(requested("GET /api/v1/threads/t1"))
    }

    @Test fun `reply opens the panel for the newest open message, and its tiles compose`() {
        val navigator = show()
        compose.onNodeWithContentDescription("Reply").performClick()
        waitForText("Forward")
        // One recipient only: no "Reply all".
        compose.onNodeWithText("Reply all").assertDoesNotExist()
        compose.onNodeWithText("Ask AI").assertExists()
        compose.onNodeWithText("Reply").performClick()
        compose.waitForIdle()
        assertEquals(Route.Compose(mode = ComposeMode.Reply, sourceMessageId = 2), navigator.current())
    }

    @Test fun `the dots of a message open the same panel for that message`() {
        val navigator = show()
        compose.onNodeWithText("text 1").performClick()
        compose.waitUntil(timeoutMillis = TIMEOUT) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().size == 2 }
        compose.onAllNodesWithContentDescription("More")[0].performClick()
        waitForText("Forward")
        compose.onNodeWithText("Forward").performClick()
        compose.waitForIdle()
        assertEquals(Route.Compose(mode = ComposeMode.Forward, sourceMessageId = 1), navigator.current())
    }

    @Test fun `the arrows step through the list the conversation came from`() {
        val navigator = show(order = listOf("t0", "t1"))
        compose.onNodeWithContentDescription("Next conversation").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous conversation").performClick()
        compose.waitForIdle()
        assertEquals(Route.Thread("t0"), navigator.current())
        // Replaced, not pushed: back still leads to the list.
        assertEquals(2, navigator.backStack.size)
        assertEquals(listOf("t0", "t1"), navigator.threadOrder)
    }

    @Test fun `the toolbar is there while the conversation loads, and waits for it`() {
        val navigator = open()
        compose.onNodeWithContentDescription("Delete").performClick()
        compose.onNodeWithContentDescription("Reply").performClick()
        compose.onNodeWithContentDescription("Move to mailbox…").performClick()
        compose.waitForIdle()
        assertEquals(Route.Thread("t1"), navigator.current())
        compose.onAllNodesWithText("Forward").assertCountEquals(0)
        answer.countDown()
        waitForText("Subject")
        compose.onNodeWithContentDescription("Reply").performClick()
        waitForText("Forward")
    }

    @Test fun `the next conversation of the list is fetched ahead`() {
        show(order = listOf("t0", "t1", "t2"))
        await("the next conversation") { requested("GET /api/v1/threads/t2") }
        assertTrue(!requested("GET /api/v1/threads/t0"))
    }

    @Test fun `without a list there are no arrows`() {
        show()
        compose.onNodeWithContentDescription("Next conversation").assertDoesNotExist()
        compose.onNodeWithContentDescription("Previous conversation").assertDoesNotExist()
    }

    @Test fun `deleting goes on to the next conversation and takes this one out of the order`() {
        val navigator = show(order = listOf("t0", "t1", "t2"))
        compose.onNodeWithContentDescription("Delete").performClick()
        assertAsks("Delete 2 emails in this conversation?")
        assertEquals(Route.Thread("t1"), navigator.current())
        compose.onNodeWithText("Delete").performClick()
        await("the next conversation") { navigator.current() == Route.Thread("t2") }
        assertEquals(listOf("t0", "t2"), navigator.threadOrder)
        assertEquals(2, navigator.backStack.size)
        assertEquals(listOf("trash" to "1,2"), done())
    }

    @Test fun `deleting the last one of the list, or without a list, goes back`() {
        val navigator = show(order = listOf("t0", "t1"))
        compose.onNodeWithContentDescription("Delete").performClick()
        waitForText("Delete 2 emails in this conversation?")
        compose.onNodeWithText("Delete").performClick()
        await("the list") { navigator.current() == Route.Main }
        assertEquals(1, navigator.backStack.size)
    }

    @Test fun `cancelling a delete leaves everything as it was`() {
        val navigator = show(order = listOf("t0", "t1", "t2"))
        compose.onNodeWithContentDescription("Delete").performClick()
        assertAsks("Delete 2 emails in this conversation?")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete 2 emails in this conversation?").assertDoesNotExist()
        assertEquals(emptyList<Pair<String, String>>(), done())
        assertEquals(Route.Thread("t1"), navigator.current())
    }

    @Test fun `the question is still there after a rotation`() {
        show()
        compose.onNodeWithContentDescription("Delete").performClick()
        assertAsks("Delete 2 emails in this conversation?")
        restoring.emulateSavedInstanceStateRestore()
        assertAsks("Delete 2 emails in this conversation?")
        compose.onNodeWithText("Delete").performClick()
        await("the delete") { done() == listOf("trash" to "1,2") }
    }

    @Test fun `delete in the panel is about one message and says so`() {
        val navigator = show()
        openPanel()
        compose.onNodeWithText("Delete").performClick()
        assertAsks("Delete this email?")
        // The panel is gone, so this is the alert's.
        compose.onNodeWithText("Forward").assertDoesNotExist()
        compose.onNodeWithText("Delete").performClick()
        await("the delete") { done() == listOf("trash" to "2") }
        assertEquals("the other message is still here", Route.Thread("t1"), navigator.current())
    }

    @Test fun `junk asks, for the message and for the conversation`() {
        show()
        openPanel()
        compose.onNodeWithText("Move to Junk").performScrollTo().performClick()
        assertAsks("Move this email to Junk?")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        openPanel()
        compose.onNodeWithText("Move conversation to Junk").performScrollTo().performClick()
        assertAsks("Move 2 emails in this conversation to Junk?")
        compose.onNodeWithText("Move to Junk").performClick()
        await("the move") { done() == listOf("junk" to "1,2") }
    }

    @Test fun `moving to a folder happens at once, moving to Trash asks`() {
        show()
        compose.onNodeWithContentDescription("Move to mailbox…").performClick()
        waitForText("Work")
        compose.onNodeWithText("Trash").performClick()
        assertAsks("Delete 2 emails in this conversation?")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Move to mailbox…").performClick()
        waitForText("Work")
        compose.onNodeWithText("Work").performClick()
        await("the move") { done() == listOf("move" to "1,2") }
    }

    @Test fun `archiving happens at once`() {
        show()
        compose.onNodeWithContentDescription("Archive").performClick()
        await("the archive") { done() == listOf("archive" to "1,2") }
    }
}

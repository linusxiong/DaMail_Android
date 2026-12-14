package app.damail.android.feature.reader

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.Session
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.nav.core.NavBackStack

/**
 * The whole screen on the real network and cache stack against MockWebServer: it must load, show the
 * messages, mark them read and survive the top bar. (A WebView cannot render under Robolectric.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThreadScreenSmokeTest {
    @get:Rule val compose = createComposeRule()
    private val server = MockWebServer()
    private val requests = mutableListOf<String>()

    @Before fun setUp() {
        val body = DamailJson.encodeToString(
            MailThread.serializer(),
            thread(message(1, html = null), message(2, seen = false, html = null)),
        )
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    synchronized(requests) { requests += "${request.method} ${request.url.encodedPath}" }
                    val json = if (request.url.encodedPath.startsWith("/api/v1/threads/")) body else """{"updated":1}"""
                    return MockResponse.Builder().addHeader("Content-Type", "application/json").body(json).build()
                }
            }
        server.start()
    }

    @After fun tearDown() = server.close()

    @Test fun `the thread screen loads, shows the messages and reads the unread one`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val graph = AppGraph(context, isDebug = false, versionName = "test")
        runBlocking { graph.sessionStore.save(Session(server.url("/").toString(), 1, "tester")) }
        compose.setContent {
            val backStack = androidx.compose.runtime.remember { NavBackStack().also { it.add(Route.Main) } }
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides Navigator(backStack)) {
                DamailTheme { ThreadScreen(Route.Thread("t1")) }
            }
        }
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Subject").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(timeoutMillis = 10_000) { synchronized(requests) { requests.any { it == "POST /api/v1/messages/batch" } } }
        // Two "More" menus: the message's and the top bar's. Open the top bar one.
        compose.onAllNodesWithContentDescription("More")[1].performClick()
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Ask AI").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(synchronized(requests) { "GET /api/v1/threads/t1" in requests })
    }
}

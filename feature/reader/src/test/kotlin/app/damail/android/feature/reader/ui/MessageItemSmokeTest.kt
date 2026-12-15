package app.damail.android.feature.reader.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import app.damail.android.core.model.Amount
import app.damail.android.core.model.Extracted
import app.damail.android.core.model.Insight
import app.damail.android.core.model.MessageSecurity
import app.damail.android.core.model.Risk
import app.damail.android.core.model.SecuritySignal
import app.damail.android.core.model.UnsubscribeInfo
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.reader.FakeFiles
import app.damail.android.feature.reader.FakeReader
import app.damail.android.feature.reader.ThreadViewModel
import app.damail.android.feature.reader.message
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Composition smoke test: text-only messages (no WebView, no network) with the cards a message can carry. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageItemSmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a message with every card composes`() {
        val vm = ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1")
        val security =
            MessageSecurity(verdict = Risk.Dangerous, signals = listOf(SecuritySignal("link_ip", params = mapOf("host" to "203.0.113.9"))))
        val insight =
            Insight(
                summary = "Short summary",
                extracted = Extracted(codes = listOf("123456"), amounts = listOf(Amount(1.5, "USD")), actionItems = listOf("Reply")),
            )
        val open = message(1, html = null, insight = insight).copy(security = security)
        val collapsed = message(2, seen = false, html = null)
        val screen = ScreenActions({ _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> })
        compose.setContent {
            DamailTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MessageItem(open, true, false, false, false, false, false, emptySet(), vm, screen)
                    MessageItem(collapsed, false, false, false, false, false, false, emptySet(), vm, screen)
                }
            }
        }
        compose.onNodeWithText("High risk: suspected phishing email").assertExists()
        // Reply and Forward float over the page (ThreadScreen); a message no longer carries buttons of its own.
        compose.onAllNodesWithText("Reply").assertCountEquals(0)
        compose.onNodeWithText("Short summary").assertExists()
        compose.onNodeWithText("123456", substring = true).assertExists()
        compose.onNodeWithText("text 2").assertExists()
    }

    @Test fun `the quick actions are icons with descriptions, not text buttons`() {
        val vm = ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1")
        val own = message(1, folder = "Sent", special = "\\Sent", html = null, insight = Insight(summary = "Short summary"))
        val list = message(2, html = null).copy(unsubscribe = UnsubscribeInfo(method = "one-click"))
        val screen = ScreenActions({ _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> })
        compose.setContent {
            DamailTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MessageItem(own, true, false, false, false, false, false, emptySet(), vm, screen)
                    MessageItem(list, true, false, false, false, false, false, emptySet(), vm, screen)
                }
            }
        }
        compose.onAllNodesWithContentDescription("Translate").assertCountEquals(2)
        compose.onNodeWithContentDescription("Follow up").assertExists()
        compose.onNodeWithContentDescription("Re-analyze").assertExists()
        compose.onNodeWithContentDescription("Unsubscribe").assertExists()
        // The words themselves are gone: only the descriptions carry them.
        for (word in listOf("Translate", "Unsubscribe", "Re-analyze")) compose.onAllNodesWithText(word).assertCountEquals(0)
    }

    @Test fun `an html message builds the locked-down webview`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val graph = app.damail.android.core.data.AppGraph(context, isDebug = false, versionName = "test")
        val vm = ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1")
        val html = message(3, html = """<p>Hello <img src="cid:logo"> <a href="https://example.com">link</a></p>""")
        val screen = ScreenActions({ _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> })
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(app.damail.android.core.ui.LocalAppGraph provides graph) {
                DamailTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        MessageItem(html, true, false, false, false, false, false, emptySet(), vm, screen)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithText("Forward").assertCountEquals(0)
    }
}

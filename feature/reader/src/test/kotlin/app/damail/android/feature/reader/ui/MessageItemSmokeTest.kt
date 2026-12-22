package app.damail.android.feature.reader.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.damail.android.core.model.Amount
import app.damail.android.core.model.Extracted
import app.damail.android.core.model.Insight
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.MessageSecurity
import app.damail.android.core.model.Risk
import app.damail.android.core.model.SecuritySignal
import app.damail.android.core.model.Translation
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.reader.FakeFiles
import app.damail.android.feature.reader.FakeReader
import app.damail.android.feature.reader.ThreadViewModel
import app.damail.android.feature.reader.message
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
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

    private fun actions(panel: (MessageDetail) -> Unit = {}, copy: (String) -> Unit = {}) =
        ScreenActions({ _, _ -> }, {}, {}, {}, panel, { text, _ -> copy(text) })

    @Composable
    private fun Item(
        message: MessageDetail,
        vm: ThreadViewModel,
        screen: ScreenActions,
        expanded: Boolean = true,
        subject: String? = null,
    ) = MessageItem(message, expanded, subject == null, subject, false, false, false, emptySet(), vm, screen)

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
        var copied: String? = null
        val screen = actions(copy = { copied = it })
        compose.setContent {
            DamailTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Item(open, vm, screen)
                    Item(collapsed, vm, screen, expanded = false)
                }
            }
        }
        compose.onNodeWithText("High risk: suspected phishing email").assertExists()
        // Replying is the toolbar's and the panel's business; a message carries no buttons of its own.
        compose.onAllNodesWithText("Forward").assertCountEquals(0)
        // The summary is the business of the page's head.
        compose.onAllNodesWithText("Short summary").assertCountEquals(0)
        compose.onNodeWithText("Reply").assertExists()
        compose.onNodeWithText("$1.50").assertExists()
        compose.onNodeWithText("123456").performClick()
        assertEquals("123456", copied)
        compose.onNodeWithText("text 2").assertExists()
    }

    @Test fun `a single message carries the subject and opens its details from the header`() {
        val vm = ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1")
        val message = message(1, html = null)
        compose.setContent { DamailTheme { Column { Item(message, vm, actions(), subject = "Lunch on Friday") } } }
        compose.onNodeWithText("Lunch on Friday").assertExists()
        // Its one panel is behind the toolbar's reply button: no dots here.
        compose.onAllNodesWithContentDescription("More").assertCountEquals(0)
        compose.onAllNodesWithText("Mailbox").assertCountEquals(0)
        compose.onNodeWithText("Sender 1").performClick()
        compose.onNodeWithText("Mailbox").assertExists()
        compose.onNodeWithText("Sender 1 <sender1@example.com>").assertExists()
        compose.onNodeWithText("me@local.test · Inbox").assertExists()
    }

    @Test fun `a long press on the header opens the panel, folded or not`() {
        val vm = ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1")
        val opened = mutableListOf<Long>()
        val screen = actions(panel = { opened += it.id })
        compose.setContent {
            DamailTheme {
                Column {
                    Item(message(1, html = null), vm, screen)
                    Item(message(2, html = null), vm, screen, expanded = false)
                }
            }
        }
        compose.onNodeWithText("Sender 1").performTouchInput { longClick() }
        compose.onNodeWithText("Sender 2").performTouchInput { longClick() }
        assertEquals(listOf(1L, 2L), opened)
    }

    @Test fun `a translation says so in one line with the way back`() {
        val vm = ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1")
        val translated = message(1, html = null).copy(translation = Translation("English", "Friday lunch", "Translated text"))
        compose.setContent { DamailTheme { Column { Item(translated, vm, actions()) } } }
        compose.onNodeWithText("Translated to English · Friday lunch").assertExists()
        compose.onNodeWithText("Translated text").assertExists()
        compose.onNodeWithText("Show original").performClick()
        assertEquals(setOf(1L), vm.state.value.showOriginal)
    }

    @Test fun `an html message builds the locked-down webview`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val graph = app.damail.android.core.data.AppGraph(context, isDebug = false, versionName = "test")
        val vm = ThreadViewModel(FakeReader(), FakeFiles(), MutableSharedFlow(), MutableStateFlow(false), "t1")
        val html = message(3, html = """<p>Hello <img src="cid:logo"> <a href="https://example.com">link</a></p>""")
        val screen = actions()
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(app.damail.android.core.ui.LocalAppGraph provides graph) {
                DamailTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Item(html, vm, screen)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithText("Forward").assertCountEquals(0)
    }
}

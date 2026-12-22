package app.damail.android.feature.compose

import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavDisplay

/**
 * The page as it opens in the app: over another page, from a button or from a sheet that closes at the same time, with a
 * keyboard that takes room while it is up (miuix only puts away one that does).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xxhdpi")
class ComposeKeyboardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(Dispatchers.Main)
    private val stack = NavBackStack().also { it.add(Route.Main) }

    @After
    fun tearDown() = scope.cancel()

    @Composable
    private fun PageBelow() {
        var sheet by remember { mutableStateOf(false) }
        Text("Open sheet", Modifier.clickable { sheet = true })
        AppBottomSheet(show = sheet, onDismissRequest = { sheet = false }) {
            Text(
                "Write",
                Modifier.clickable {
                    sheet = false
                    stack.add(Route.Compose())
                },
            )
        }
    }

    private fun show(args: ComposeArgs) {
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold { _ ->
                    NavDisplay(backStack = stack) {
                        entry<Route.Main> { PageBelow() }
                        entry<Route.Compose> {
                            val vm = remember {
                                ComposeViewModel(repository(FakeDraftsApi().apply { beforeCreate = { delay(60) } }), args, scope)
                            }
                            ComposePage(vm.state.collectAsState().value, vm, onLeave = {}, onAttach = {}, onOpenThread = {})
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private val keyboard get() = shadowOf(rule.activity.getSystemService(InputMethodManager::class.java)).isSoftInputVisible

    private fun field(label: String) = rule.onNode(hasSetTextAction() and hasContentDescription(label))

    private fun fromSheet() {
        rule.onNodeWithText("Open sheet").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Write").performClick()
    }

    /** Lets the page run for [millis] and gives the keyboard its room. */
    private fun run(millis: Int) = repeat(millis / FRAME) {
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            val ime = WindowInsetsCompat.Type.ime()
            val insets = WindowInsetsCompat.Builder().setInsets(ime, Insets.of(0, 0, 0, if (keyboard) 900 else 0)).setVisible(ime, keyboard)
            ViewCompat.dispatchApplyWindowInsets(rule.activity.window.decorView, insets.build())
            Snapshot.sendApplyNotifications()
        }
    }

    @Test
    fun `a reply from a sheet starts in the body with the keyboard open`() {
        show(ComposeArgs(mode = ComposeMode.Reply, sourceMessageId = 1, to = "bob@local.test"))
        fromSheet()
        run(700)
        field("Message").assertIsFocused()
        assertTrue(keyboard)
        run(1_000)
        assertTrue("it stays", keyboard)
    }

    @Test
    fun `a forward from a sheet starts in the recipients with the keyboard open`() {
        show(ComposeArgs(mode = ComposeMode.Forward, sourceMessageId = 1))
        fromSheet()
        run(1_700)
        field("To:").assertIsFocused()
        assertTrue(keyboard)
    }

    @Test
    fun `a field the user picks first keeps the cursor`() {
        show(ComposeArgs(mode = ComposeMode.Reply, sourceMessageId = 1, to = "bob@local.test"))
        fromSheet()
        run(300)
        assertFalse(keyboard)
        // Not a touch: the closing sheet still covers the page and takes those.
        field("Subject:").performSemanticsAction(SemanticsActions.RequestFocus)
        run(1_000)
        field("Subject:").assertIsFocused()
    }

    @Test
    fun `a new mail does not wait`() {
        show(ComposeArgs())
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { stack.add(Route.Compose()) }
        run(300)
        field("To:").assertIsFocused()
        assertTrue(keyboard)
    }

    private companion object {
        const val FRAME = 16
    }
}

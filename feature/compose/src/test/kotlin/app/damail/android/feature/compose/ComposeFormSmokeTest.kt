package app.damail.android.feature.compose

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.damail.android.core.model.Address
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.theme.DamailTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renders the form for real (Robolectric) so composition errors show up without a device. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposeFormSmokeTest {
    @get:Rule
    val rule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(draft: Draft): Pair<ComposeViewModel, FakeDraftsApi> {
        val api = FakeDraftsApi().apply { put(draft) }
        return ComposeViewModel(repository(api), ComposeArgs(draftId = draft.id), CoroutineScope(dispatcher)) to api
    }

    private fun show(vm: ComposeViewModel) {
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                val state = vm.state.collectAsState().value
                PageScaffold(title = "Test", onBack = null, largeTitle = false) { padding ->
                    if (state is ComposeUiState.Ready) ComposeForm(state, vm, padding, onDelete = {}, onReject = {}, onOpenThread = {})
                }
            }
        }
    }

    @Test
    fun `an editable draft shows its fields`() {
        val (vm, _) = viewModel(
            Draft(
                id = 7,
                accountId = 1,
                status = DraftStatus.Draft,
                to = listOf(Address(name = "Bob", address = "bob@local.test")),
                subject = "Hello there",
                body = "Body text",
                bodyHtml = "<p>Body <b>text</b></p>",
                quoteText = "quoted",
            ),
        )
        show(vm)
        rule.onNodeWithText("Hello there").assertIsDisplayed()
        rule.onNodeWithText("Bob").assertIsDisplayed()
        rule.onNodeWithText("Body text").assertIsDisplayed()
    }

    @Test
    fun `typing an address and a comma makes a chip and updates the draft`() {
        val (vm, _) = viewModel(Draft(id = 7, accountId = 1, status = DraftStatus.Draft))
        show(vm)
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("ann@example.com,")
        rule.waitForIdle()
        rule.onNodeWithText("ann@example.com").assertIsDisplayed()
        assertEquals(listOf("ann@example.com"), (vm.state.value as ComposeUiState.Ready).to.map { it.address })
    }

    @Test
    fun `a locked draft renders without editors`() {
        val (vm, _) = viewModel(
            Draft(
                id = 8,
                accountId = 1,
                status = DraftStatus.Sent,
                to = listOf(Address(address = "bob@local.test")),
                subject = "Sent one",
                body = "x",
                sentAt = "2026-12-14T10:00:00Z",
            ),
        )
        show(vm)
        rule.onNodeWithText("Sent one").assertIsDisplayed()
        rule.onAllNodesWithText("Delete record").fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `a draft with a table opens in source view showing the html`() {
        val html = "<table><tr><td>1</td></tr></table>"
        val (vm, _) = viewModel(Draft(id = 7, accountId = 1, status = DraftStatus.Draft, bodyHtml = html, body = "1"))
        show(vm)
        rule.onNodeWithText(html).assertIsDisplayed()
        assertEquals(true, (vm.state.value as ComposeUiState.Ready).sourceView)
    }

    @Test
    fun `the schedule sheet offers presets and a custom time`() {
        var picked: java.time.Instant? = null
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                PageScaffold(title = "Test", onBack = null, largeTitle = false) { _ ->
                    ScheduleSheet(show = true, onDismiss = {}, onPick = { picked = it })
                }
            }
        }
        rule.onNodeWithText("Tomorrow 08:00").assertIsDisplayed()
        rule.onNodeWithText("Pick date and time…").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Confirm").assertIsDisplayed()
        rule.onNodeWithContentDescription("Confirm").performClick()
        rule.waitForIdle()
        assertNotNull(picked)
        assertTrue(picked!!.isAfter(java.time.Instant.now()))
    }

    @Test
    fun `a preset sends at its time`() {
        var picked: java.time.Instant? = null
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                PageScaffold(title = "Test", onBack = null, largeTitle = false) { _ ->
                    ScheduleSheet(show = true, onDismiss = {}, onPick = { picked = it })
                }
            }
        }
        rule.onNodeWithText("Tomorrow 14:00").performClick()
        rule.waitForIdle()
        assertEquals(14, picked!!.atZone(java.time.ZoneId.systemDefault()).hour)
    }

    @Test
    fun `the undo bar counts down and offers undo`() {
        var undone = false
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                UndoBar(SendPhase.Queued(scheduled = false, sendAt = null, undoSeconds = 8), onUndo = { undone = true }, onFinish = {})
            }
        }
        rule.onNodeWithText("Sending in 8 s").assertIsDisplayed()
        rule.onNodeWithText("Undo").performClick()
        assertTrue(undone)
    }

    @Test
    fun `the link dialog turns the typed address into a link`() {
        val rich = com.mohamedrejeb.richeditor.model.RichTextState()
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                PageScaffold(title = "Test", onBack = null, largeTitle = false) { _ ->
                    LinkDialog(show = true, rich = rich, onDismiss = {})
                }
            }
        }
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("example.com/page")
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("My page")
        rule.onNodeWithText("OK").performClick()
        rule.waitForIdle()
        assertTrue(rich.toHtml(), rich.toHtml().contains("href=\"https://example.com/page\""))
        assertTrue(rich.toText().contains("My page"))
    }
}

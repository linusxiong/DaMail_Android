package app.damail.android.feature.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import app.damail.android.core.model.Address
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftAttachment
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.theme.DamailTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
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
import top.yukonga.miuix.kmp.basic.Scaffold

/** Renders the form for real (Robolectric) so composition errors show up without a device. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xxhdpi")
class ComposeFormSmokeTest {
    @get:Rule
    val rule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(draft: Draft, book: List<Address> = emptyList()): Pair<ComposeViewModel, FakeDraftsApi> {
        val api = FakeDraftsApi().apply { put(draft) }
        return ComposeViewModel(repository(api), ComposeArgs(draftId = draft.id), CoroutineScope(dispatcher), addressBook = { book }) to api
    }

    private var left = 0

    private fun show(vm: ComposeViewModel) = rule.setContent { Page(vm) }

    @Composable
    private fun Page(vm: ComposeViewModel) {
        DamailTheme(dynamicColor = false) {
            // The root scaffold hosts dialogs and sheets, as in the app.
            Scaffold { _ ->
                ComposePage(vm.state.collectAsState().value, vm, onLeave = { left++ }, onAttach = {}, onOpenThread = {})
            }
        }
    }

    private fun ready(vm: ComposeViewModel) = vm.state.value as ComposeUiState.Ready

    private fun draft(block: Draft.() -> Draft = { this }) = Draft(id = 7, accountId = 1, status = DraftStatus.Draft).block()

    private fun field(label: String) = rule.onNode(hasSetTextAction() and hasContentDescription(label))

    @Test
    fun `an editable draft shows its fields and is titled by its subject`() {
        val (vm, _) = viewModel(
            draft {
                copy(
                    to = listOf(Address(name = "Bob", address = "bob@local.test")),
                    subject = "Hello there",
                    body = "Body text",
                    bodyHtml = "<p>Body <b>text</b></p>",
                    quoteText = "quoted",
                )
            },
        )
        show(vm)
        rule.onNode(hasText("Hello there") and !hasSetTextAction()).assertIsDisplayed()
        field("Subject:").assertTextContains("Hello there")
        rule.onNodeWithText("Bob").assertIsDisplayed()
        rule.onNodeWithText("Body text").assertIsDisplayed()
        rule.onNodeWithText("quoted").assertIsDisplayed()
        field("Subject:").performTextClearance()
        rule.onNodeWithText("New message").assertIsDisplayed()
    }

    @Test
    fun `the page opens over a few frames, header first`() {
        val (vm, _) = viewModel(draft { copy(subject = "Hello there") })
        rule.mainClock.autoAdvance = false
        show(vm)
        field("Subject:").assertIsDisplayed()
        field("Message").assertDoesNotExist()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        field("Message").assertIsDisplayed()
        rule.onNodeWithContentDescription("Attach").assertIsDisplayed()
    }

    @Test
    fun `a page that comes back is where it was`() {
        val (vm, _) = viewModel(
            draft {
                copy(subject = "Hello", bodyHtml = List(60) { "<p>Line $it</p>" }.joinToString(""), quoteText = "The end")
            },
        )
        val restoring = StateRestorationTester(rule)
        restoring.setContent { Page(vm) }
        rule.onNodeWithText("The end").performScrollTo()
        val before = rule.onNodeWithText("The end").getBoundsInRoot().top
        restoring.emulateSavedInstanceStateRestore()
        assertEquals(before, rule.onNodeWithText("The end").getBoundsInRoot().top)
    }

    @Test
    fun `typing an address and a comma makes a chip and updates the draft`() {
        val (vm, _) = viewModel(draft())
        show(vm)
        field("To:").performTextInput("ann@example.com,")
        rule.waitForIdle()
        rule.onNodeWithText("ann@example.com").assertIsDisplayed()
        assertEquals(listOf("ann@example.com"), ready(vm).to.map { it.address })
    }

    @Test
    fun `a chip is selected by the first tap and removed by the second`() {
        val (vm, _) = viewModel(draft { copy(to = listOf(Address(name = "Bob", address = "bob@local.test"))) })
        show(vm)
        rule.onNodeWithText("Bob").performClick()
        rule.waitForIdle()
        assertEquals(1, ready(vm).to.size)
        rule.onNodeWithText("Bob").performClick()
        rule.waitForIdle()
        assertTrue(ready(vm).to.isEmpty())
    }

    @Test
    fun `send is off without a recipient and takes an address that is still being typed`() {
        val (vm, api) = viewModel(draft { copy(subject = "Hi") })
        show(vm)
        rule.onNodeWithContentDescription("Send").assertIsNotEnabled()
        field("To:").performTextInput("ann@exa")
        rule.onNodeWithContentDescription("Send").assertIsNotEnabled()
        field("To:").performTextInput("mple.com")
        rule.onNodeWithContentDescription("Send").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertTrue(api.calls.contains("SEND 7"))
        assertEquals(listOf("ann@example.com"), api.drafts.getValue(7).to.map { it.address })
        rule.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    fun `a new mail starts in the recipients, and an undo does not raise the keyboard again`() {
        val vm = ComposeViewModel(repository(FakeDraftsApi()), ComposeArgs(), CoroutineScope(dispatcher))
        show(vm)
        rule.waitForIdle()
        field("To:").assertIsFocused().performTextInput("ann@example.com,")
        field("Subject:").performTextInput("Hi")
        rule.onNodeWithContentDescription("Send").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("ann@example.com").assertIsDisplayed()
        rule.onAllNodes(isFocused() and hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun `an existing draft opens for reading`() {
        val (vm, _) = viewModel(draft())
        show(vm)
        rule.waitForIdle()
        rule.onAllNodes(isFocused() and hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun `cc, bcc and from are one line that unfolds`() {
        val (vm, _) = viewModel(draft())
        show(vm)
        rule.onAllNodes(hasContentDescription("Cc:")).assertCountEquals(0)
        rule.onNodeWithText("Cc/Bcc, From:").performClick()
        rule.waitForIdle()
        field("Cc:").assertIsFocused().performTextInput("ann@example.com,")
        field("Bcc:").performTextInput("bob@example.com,")
        rule.waitForIdle()
        assertEquals(listOf("ann@example.com"), ready(vm).cc.map { it.address })
        assertEquals(listOf("bob@example.com"), ready(vm).bcc.map { it.address })
        rule.onNodeWithText("From:").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("bob@local.test").performClick()
        rule.waitForIdle()
        assertEquals(2L, ready(vm).accountId)
    }

    @Test
    fun `closing a mail with something in it asks, and keeping it leaves`() {
        val (vm, api) = viewModel(draft())
        show(vm)
        field("Subject:").performTextInput("Notes")
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        assertEquals(0, left)
        rule.onNodeWithText("Save draft").performClick()
        rule.waitForIdle()
        assertEquals(1, left)
        assertTrue(api.drafts.containsKey(7))
    }

    @Test
    fun `closing can delete the draft without a second question`() {
        val (vm, api) = viewModel(draft())
        show(vm)
        field("Subject:").performTextInput("Notes")
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete draft").performClick()
        rule.waitForIdle()
        assertTrue(api.drafts.isEmpty())
        assertEquals(1, left)
    }

    @Test
    fun `a mail without a subject is asked about, and only goes after a yes`() {
        val (vm, api) = viewModel(draft { copy(to = listOf(Address(address = "bob@local.test")), body = "x", bodyHtml = "<p>x</p>") })
        val restoring = StateRestorationTester(rule)
        restoring.setContent { Page(vm) }
        rule.onNodeWithContentDescription("Send").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Send without a subject?").assertIsDisplayed()
        assertTrue(api.sendRequests.isEmpty())

        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Send without a subject?").assertDoesNotExist()
        assertTrue(api.sendRequests.isEmpty())
        assertEquals(DraftStatus.Draft, ready(vm).status)

        rule.onNodeWithContentDescription("Send").performClick()
        rule.waitForIdle()
        restoring.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Send without a subject?").assertIsDisplayed()
        rule.onNodeWithText("Send").performClick()
        rule.waitForIdle()
        assertEquals(1, api.sendRequests.size)
        rule.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    fun `an announced attachment that is missing is asked about`() {
        val (vm, api) = viewModel(
            draft {
                copy(
                    to = listOf(Address(address = "bob@local.test")),
                    subject = "Plan",
                    body = "The plan is attached.",
                    bodyHtml = "<p>The plan is attached.</p>",
                )
            },
        )
        show(vm)
        rule.onNodeWithContentDescription("Send").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Send without an attachment?").assertIsDisplayed()
        rule.onNodeWithText("Your message mentions an attachment").assertIsDisplayed()
        assertTrue(api.sendRequests.isEmpty())
        rule.onNodeWithText("Send").performClick()
        rule.waitForIdle()
        assertEquals(1, api.sendRequests.size)
    }

    @Test
    fun `sending again after a failure does not ask`() {
        val (vm, api) = viewModel(
            draft {
                copy(status = DraftStatus.Failed, to = listOf(Address(address = "bob@local.test")), body = "x", bodyHtml = "<p>x</p>")
            },
        )
        show(vm)
        rule.onNodeWithText("Send again").performClick()
        rule.waitForIdle()
        assertEquals(1, api.sendRequests.size)
    }

    @Test
    fun `a file is taken off the mail only after a yes`() {
        val files = listOf(DraftAttachment("7/a.pdf", "a.pdf"), DraftAttachment("7/b.pdf", "b.pdf"))
        val (vm, api) = viewModel(draft { copy(subject = "Files", attachments = files) })
        show(vm)
        rule.onAllNodes(hasContentDescription("Remove"))[1].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete this attachment?").assertIsDisplayed()
        rule.onAllNodesWithText("b.pdf").assertCountEquals(2)
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete this attachment?").assertDoesNotExist()
        assertEquals(2, ready(vm).attachments.size)

        rule.onAllNodes(hasContentDescription("Remove"))[1].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertEquals(listOf("a.pdf"), ready(vm).attachments.map { it.filename })
        assertEquals(listOf("DELETE_ATT 7/1"), api.calls.filter { it.startsWith("DELETE_ATT") })
        // The last one takes the cards with it, but not the question about it.
        rule.onNodeWithContentDescription("Remove").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertTrue(ready(vm).attachments.isEmpty())
        rule.onNodeWithText("Delete this attachment?").assertDoesNotExist()
    }

    @Test
    fun `closing an unchanged draft just leaves`() {
        val (vm, _) = viewModel(draft { copy(subject = "Old one", bodyHtml = "<p>x</p>", body = "x") })
        show(vm)
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        assertEquals(1, left)
    }

    @Test
    fun `the format buttons unfold beside the tools and act on the body`() {
        val (vm, api) = viewModel(draft())
        show(vm)
        rule.onAllNodes(hasContentDescription("Bold")).assertCountEquals(0)
        rule.onNodeWithContentDescription("Format").performClick()
        rule.waitForIdle()
        field("Message").assertIsFocused()
        rule.onNodeWithContentDescription("Bold").performClick()
        field("Message").performTextInput("loud")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Save draft").performClick()
        runBlocking { vm.flushNow() }
        rule.waitForIdle()
        val html = api.drafts.getValue(7).bodyHtml.orEmpty()
        assertTrue(html, html.contains("loud") && Regex("<(b|strong|span)").containsMatchIn(html))
    }

    @Test
    fun `more holds send later, the switches and delete`() {
        val (vm, api) = viewModel(draft { copy(to = listOf(Address(address = "bob@local.test")), subject = "Hi", quoteText = "quoted") })
        show(vm)
        rule.onNodeWithContentDescription("More").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("3 days").performClick()
        rule.onNodeWithText("Include original message").performClick()
        rule.waitForIdle()
        assertEquals(3, ready(vm).followUpDays)
        assertEquals(false, ready(vm).includeQuote)
        rule.onNodeWithText("Delete draft").assertExists()
        rule.onNodeWithText("Send later").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Tomorrow 08:00").performClick()
        rule.waitForIdle()
        assertNotNull(api.sendRequests.single().sendAt)
        rule.onNodeWithText("Cancel schedule").performClick()
        rule.waitForIdle()
        assertEquals(DraftStatus.Draft, api.drafts.getValue(7).status)
        rule.onNodeWithContentDescription("Send").assertIsEnabled()
    }

    @Test
    fun `an agent's mail is approved in words and can be rejected`() {
        val (vm, api) = viewModel(
            draft {
                copy(
                    status = DraftStatus.Pending,
                    source = "assistant",
                    note = "Weekly update",
                    to = listOf(Address(address = "bob@local.test")),
                    subject = "Report",
                )
            },
        )
        show(vm)
        rule.onNodeWithText("Awaiting approval · AI assistant").assertIsDisplayed()
        rule.onNodeWithText("Weekly update").assertIsDisplayed()
        rule.onNodeWithText("Approve and send").assertIsEnabled().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Approve and send this email?").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertTrue(api.sendRequests.isEmpty())
        rule.onNodeWithContentDescription("More").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Reject").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Reject this email?").assertIsDisplayed()
        rule.onNodeWithText("Reject").performClick()
        rule.waitForIdle()
        assertTrue(api.calls.any { it.startsWith("REJECT 7") })
        assertEquals(1, left)
    }

    @Test
    fun `approving sends after a yes`() {
        val (vm, api) = viewModel(
            draft { copy(status = DraftStatus.Pending, to = listOf(Address(address = "bob@local.test")), subject = "Report") },
        )
        show(vm)
        rule.onNodeWithText("Approve and send").performClick()
        rule.waitForIdle()
        assertTrue(api.sendRequests.isEmpty())
        rule.onNodeWithText("Send").performClick()
        rule.waitForIdle()
        assertEquals(1, api.sendRequests.size)
    }

    @Test
    fun `a sent mail is read only, with its conversation and the delete button`() {
        val (vm, _) = viewModel(
            Draft(
                id = 8,
                accountId = 1,
                status = DraftStatus.Sent,
                to = listOf(Address(address = "bob@local.test")),
                subject = "Sent one",
                body = "x",
                threadId = "t1",
                sentAt = "2026-12-14T10:00:00Z",
            ),
        )
        show(vm)
        rule.onAllNodesWithText("Sent one").assertCountEquals(2)
        rule.onNodeWithText("View in conversation").assertIsDisplayed()
        rule.onNodeWithContentDescription("Delete record").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete this sent record?").assertIsDisplayed()
    }

    @Test
    fun `a draft with a table opens in source view showing the html`() {
        val html = "<table><tr><td>1</td></tr></table>"
        val (vm, _) = viewModel(draft { copy(bodyHtml = html, body = "1") })
        show(vm)
        rule.onNodeWithText(html).assertIsDisplayed()
        assertEquals(true, ready(vm).sourceView)
        rule.onAllNodes(hasContentDescription("Format")).assertCountEquals(0)
    }

    @Test
    fun `contacts are picked from the address book`() {
        val book = listOf(Address(name = "Ann", address = "ann@example.com"), Address(name = "Bob", address = "bob@example.com"))
        val (vm, _) = viewModel(draft(), book)
        show(vm)
        field("To:").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Add from contacts").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Ann").performClick()
        rule.waitForIdle()
        assertEquals(listOf("ann@example.com"), ready(vm).to.map { it.address })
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

package app.damail.android.feature.compose

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.damail.android.core.data.drafts.UploadSource
import app.damail.android.core.model.Address
import app.damail.android.core.model.BodyFormat
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftAttachment
import app.damail.android.core.model.DraftStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okio.Buffer
import okio.Source
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ComposeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-14T10:00:00Z")

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Fixture(val api: FakeDraftsApi, val scope: CoroutineScope, val args: ComposeArgs, now: Instant) {
        val store = ViewModelStore()
        val vm: ComposeViewModel = ViewModelProvider.create(
            store,
            viewModelFactory { initializer { ComposeViewModel(repository(api), args, scope, now = { now }, zone = { ZoneId.of("UTC") }) } },
        )[ComposeViewModel::class]

        val ready get() = vm.state.value as ComposeUiState.Ready
    }

    private fun TestScope.open(api: FakeDraftsApi = FakeDraftsApi(), args: ComposeArgs = ComposeArgs()): Fixture =
        Fixture(api, this, args, now).also { runCurrent() }

    private fun existing(id: Long = 7, block: Draft.() -> Draft = { this }) = Draft(
        id = id,
        accountId = 1,
        to = listOf(Address(address = "bob@local.test")),
        subject = "Hello",
        body = "Hi",
        revision = 3,
        status = DraftStatus.Draft,
    ).block()

    @Test
    fun `a new mail creates a draft in the first enabled mailbox`() = runTest(dispatcher) {
        val f = open(args = ComposeArgs(mode = ComposeMode.New, to = "bob@local.test"))
        assertEquals(1L, f.api.createRequests.single().accountId)
        assertEquals("bob@local.test", f.api.createRequests.single().to)
        assertEquals(100L, f.vm.draftId.value)
        assertTrue(f.vm.state.value is ComposeUiState.Ready)
    }

    @Test
    fun `a mailto recipient list is cleaned before it reaches the server`() = runTest(dispatcher) {
        val f = open(args = ComposeArgs(mode = ComposeMode.New, to = "Ann <ann@example.com>, junk, bob@local.test"))
        assertEquals("Ann <ann@example.com>, bob@local.test", f.api.createRequests.single().to)
        val none = open(args = ComposeArgs(mode = ComposeMode.New, to = "junk"))
        assertNull(none.api.createRequests.single().to)
    }

    @Test
    fun `a mailto link brings cc, bcc, subject and body into the new draft`() = runTest(dispatcher) {
        val args = ComposeArgs(
            mode = ComposeMode.New,
            to = "ann@example.com",
            cc = "Bob <bob@local.test>, junk",
            bcc = "carol@example.com",
            subject = "Lunch?",
            body = "Noon at the usual place.\nBring the notes.",
        )
        val request = open(args = args).api.createRequests.single()
        assertEquals("ann@example.com", request.to)
        assertEquals("Bob <bob@local.test>", request.cc)
        assertEquals("carol@example.com", request.bcc)
        assertEquals("Lunch?", request.subject)
        assertEquals("Noon at the usual place.\nBring the notes.", request.body)
    }

    @Test
    fun `link text never replaces the subject and quote of a reply`() = runTest(dispatcher) {
        val request = open(
            args = ComposeArgs(mode = ComposeMode.Reply, sourceMessageId = 55, subject = "x", body = "y"),
        ).api.createRequests.single()
        assertNull(request.subject)
        assertNull(request.body)
    }

    @Test
    fun `a reply is created from the source message and lets the server pick the mailbox`() = runTest(dispatcher) {
        val f = open(args = ComposeArgs(mode = ComposeMode.Reply, sourceMessageId = 55))
        val request = f.api.createRequests.single()
        assertEquals(55L, request.sourceMessageId)
        assertNull(request.accountId)
        assertEquals("Re: source", f.ready.initialSubject)
        assertEquals("On a day, someone wrote:", f.ready.quoteText)
    }

    @Test
    fun `opening an existing draft does not create another`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        assertTrue(api.createRequests.isEmpty())
        assertEquals("Hello", f.ready.initialSubject)
        assertEquals(3, f.ready.revision)
        assertEquals(ComposeUiState.Ready::class, f.vm.state.value::class)
    }

    @Test
    fun `a draft that already exists is not created again after the screen is recreated`() = runTest(dispatcher) {
        val api = FakeDraftsApi()
        val first = open(api, ComposeArgs(mode = ComposeMode.New))
        val id = first.vm.draftId.value
        // Process death: the route is restored with the id the screen remembered.
        open(api, ComposeArgs(draftId = id, mode = ComposeMode.New))
        assertEquals(1, api.createRequests.size)
    }

    @Test
    fun `typing saves everything after the pause and tracks the server revision`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.onSubject("Hello again")
        f.vm.onBody("Body text", "<p>Body text</p>")
        advanceTimeBy(900)
        assertTrue(api.patches.isEmpty())
        advanceTimeBy(200)
        runCurrent()
        val patch = api.patches.single()
        assertEquals(JsonPrimitive("Hello again"), patch["subject"])
        assertEquals(JsonPrimitive("<p>Body text</p>"), patch["bodyHtml"])
        assertEquals(JsonPrimitive("Body text"), patch["body"])
        assertEquals(JsonNull, patch["fromAddress"])
        assertEquals(JsonNull, patch["followUpDays"])
        assertEquals(4, f.ready.revision)
        assertEquals(SaveState.Saved, f.ready.save)
    }

    @Test
    fun `the editors reporting the loaded text unchanged does not save anything`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing { copy(bodyHtml = "<div style=\"x\">agent html</div>", body = "agent html") }) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.setBodyBaseline("<p>agent html</p>")
        f.vm.onSubject("Hello")
        f.vm.onBody("agent html", "<p>agent html</p>")
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(api.patches.isEmpty())
        // A real edit saves the new body.
        f.vm.onBody("agent html!", "<p>agent html!</p>")
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(JsonPrimitive("<p>agent html!</p>"), api.patches.single()["bodyHtml"])
    }

    @Test
    fun `recipients are sent as explicit lists so removing the last one clears them`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.setRecipients(RecipientField.To, emptyList())
        f.vm.setRecipients(RecipientField.Cc, listOf(Address(name = "Ann", address = "ann@example.com")))
        advanceTimeBy(1_100)
        runCurrent()
        val patch = api.patches.single()
        assertEquals("[]", patch["to"].toString())
        assertEquals("""[{"name":"Ann","address":"ann@example.com"}]""", patch["cc"].toString())
    }

    @Test
    fun `an out of order response never rolls the attachment list back`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.attach(listOf(memorySource("a.txt")))
        advanceUntilIdle()
        assertEquals(listOf("a.txt"), f.ready.attachments.map { it.filename })
        assertEquals(4, f.ready.revision)
        // A slow save that started before the upload answers late with an older revision.
        api.put(api.drafts.getValue(7).copy(revision = 4))
        f.vm.onSubject("late")
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(listOf("a.txt"), f.ready.attachments.map { it.filename })
        assertEquals(5, f.ready.revision)
    }

    @Test
    fun `an upload shows up as an item that disappears when the server has the file`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.attach(listOf(memorySource("big.bin", size = 10)))
        assertEquals(listOf("big.bin"), f.ready.uploads.map { it.name })
        advanceUntilIdle()
        assertTrue(f.ready.uploads.isEmpty())
        assertEquals(1, f.ready.attachments.size)
    }

    @Test
    fun `a failed upload stays visible with its error until dismissed`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply {
            put(existing())
            onUpload = { throw httpError(413, "too large") }
        }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.attach(listOf(memorySource("huge.bin")))
        advanceUntilIdle()
        val item = f.ready.uploads.single()
        assertTrue(item.error != null)
        f.vm.dismissUpload(item.id)
        assertTrue(f.ready.uploads.isEmpty())
    }

    @Test
    fun `removing an attachment looks the index up by path`() = runTest(dispatcher) {
        val attachments = listOf(DraftAttachment("7/a", "a"), DraftAttachment("7/b", "b"), DraftAttachment("7/c", "c"))
        val api = FakeDraftsApi().apply { put(existing { copy(attachments = attachments) }) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.removeAttachment("7/a")
        f.vm.removeAttachment("7/c")
        advanceUntilIdle()
        assertEquals(listOf("b"), f.ready.attachments.map { it.filename })
        assertEquals(listOf("DELETE_ATT 7/0", "DELETE_ATT 7/1"), api.calls.filter { it.startsWith("DELETE_ATT") })
    }

    @Test
    fun `sending without a recipient or content is refused locally`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing { copy(to = emptyList()) }) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.send()
        assertEquals(ComposeMessage.NeedRecipients, f.ready.message)
        f.vm.setRecipients(RecipientField.To, listOf(Address(address = "bob@local.test")))
        f.vm.setBodyBaseline("<p>Hi</p>")
        f.vm.onSubject("")
        f.vm.onBody("", null)
        f.vm.send()
        advanceUntilIdle()
        assertEquals(ComposeMessage.EmptyMail, f.ready.message)
        assertTrue(api.sendRequests.isEmpty())
        f.vm.onBody("Hi", "<p>Hi</p>")
        assertNull(f.ready.message)
    }

    @Test
    fun `a mail that seems to miss something is asked about before it goes`() = runTest(dispatcher) {
        fun ask(block: Draft.() -> Draft): SendQuestion? {
            val f = open(FakeDraftsApi().apply { put(existing(block = block)) }, ComposeArgs(draftId = 7))
            return f.vm.questionBeforeSending().also { assertTrue(f.api.sendRequests.isEmpty()) }
        }
        val file = DraftAttachment("7/a.pdf", "a.pdf")
        assertNull(ask { this })
        assertEquals(SendQuestion.NoSubject, ask { copy(subject = " ") })
        assertEquals(SendQuestion.NoAttachment, ask { copy(body = "Please find attached the plan") })
        assertNull(ask { copy(body = "Please find attached the plan", attachments = listOf(file)) })
        assertEquals(SendQuestion.NoSubjectNorAttachment, ask { copy(subject = "", body = "合同见附件") })
        assertEquals(SendQuestion.Approve, ask { copy(status = DraftStatus.Pending) })
        // One question, about what is missing: its answer sends the mail just the same.
        assertEquals(SendQuestion.NoSubject, ask { copy(status = DraftStatus.Pending, subject = "") })
    }

    @Test
    fun `a mail that is refused or was tried before is not asked about`() = runTest(dispatcher) {
        fun ask(block: Draft.() -> Draft) =
            open(FakeDraftsApi().apply { put(existing(block = block)) }, ComposeArgs(draftId = 7)).vm.questionBeforeSending()
        assertNull(ask { copy(subject = "", to = emptyList()) })
        assertNull(ask { copy(subject = "", body = "") })
        assertNull(ask { copy(subject = "", status = DraftStatus.Failed) })
        assertNull(ask { copy(subject = "", status = DraftStatus.Sent) })
    }

    @Test
    fun `send saves first and passes the saved revision`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.onSubject("Final subject")
        f.vm.send()
        advanceUntilIdle()
        assertEquals(listOf("PATCH 7", "SEND 7"), api.calls.filterNot { it.startsWith("GET") })
        val request = api.sendRequests.single()
        assertEquals(4, request.revision)
        assertNull(request.sendAt)
        val phase = f.ready.send as SendPhase.Queued
        assertFalse(phase.scheduled)
        assertEquals(10, phase.undoSeconds)
        assertEquals(DraftStatus.Queued, f.ready.status)
        assertEquals("Final subject", f.ready.initialSubject)
        assertFalse(f.ready.editable)
    }

    @Test
    fun `a send without changes does not rewrite the draft`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing { copy(status = DraftStatus.Pending, source = "assistant") }) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.send()
        advanceUntilIdle()
        assertTrue(api.patches.isEmpty())
        assertEquals(3, api.sendRequests.single().revision)
    }

    @Test
    fun `a scheduled send passes an ISO time and is reported as scheduled`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.send(scheduledAt = Instant.parse("2026-12-15T08:00:00Z"))
        advanceUntilIdle()
        assertEquals("2026-12-15T08:00:00Z", api.sendRequests.single().sendAt)
        assertTrue((f.ready.send as SendPhase.Queued).scheduled)
    }

    @Test
    fun `a conflict on send reloads the server copy instead of sending unseen changes`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing { copy(status = DraftStatus.Pending) }) }
        val f = open(api, ComposeArgs(draftId = 7))
        val generation = f.ready.generation
        // An agent edits the draft while the user is reviewing it.
        api.put(api.drafts.getValue(7).copy(subject = "Changed by agent", revision = 9))
        f.vm.send()
        advanceUntilIdle()
        assertEquals(ComposeMessage.DraftChanged, f.ready.message)
        assertEquals("Changed by agent", f.ready.initialSubject)
        assertEquals(9, f.ready.revision)
        assertTrue(f.ready.generation > generation)
        assertEquals(SendPhase.Idle, f.ready.send)
        assertEquals(DraftStatus.Pending, api.drafts.getValue(7).status)
    }

    @Test
    fun `other send errors return to editing with the error`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply {
            put(existing())
            failSend = httpError(400, "no smtp")
        }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.send()
        advanceUntilIdle()
        assertTrue((f.ready.message as ComposeMessage.Error).cause is app.damail.android.core.network.DamailException.Http)
        assertEquals(SendPhase.Idle, f.ready.send)
        assertTrue(f.ready.editable)
    }

    @Test
    fun `undo cancels the queued mail and reopens it for editing`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.send()
        advanceUntilIdle()
        f.vm.cancelQueued()
        advanceUntilIdle()
        assertEquals(DraftStatus.Draft, f.ready.status)
        assertTrue(f.ready.editable)
        assertEquals(SendPhase.Idle, f.ready.send)
    }

    @Test
    fun `closing asks only when the user wrote something and it is still there`() = runTest(dispatcher) {
        val f = open()
        assertFalse(f.vm.asksOnClose)
        f.vm.onSubject("Notes")
        assertTrue(f.vm.asksOnClose)
        f.vm.onSubject("")
        assertFalse(f.vm.asksOnClose)
        val pending = open(FakeDraftsApi().apply { put(existing { copy(status = DraftStatus.Pending) }) }, ComposeArgs(draftId = 7))
        pending.vm.onSubject("Changed while reviewing")
        assertFalse(pending.vm.asksOnClose)
        advanceUntilIdle()
    }

    @Test
    fun `leaving an untouched new draft deletes it`() = runTest(dispatcher) {
        val api = FakeDraftsApi()
        val f = open(api, ComposeArgs(mode = ComposeMode.New))
        f.store.clear()
        advanceUntilIdle()
        assertTrue(api.drafts.isEmpty())
    }

    @Test
    fun `a draft that was still being created when the screen closed is deleted afterwards`() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val api = FakeDraftsApi().apply { beforeCreate = { gate.await() } }
        val f = open(api, ComposeArgs(mode = ComposeMode.New))
        assertTrue(f.vm.state.value is ComposeUiState.Loading)
        f.store.clear()
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(api.drafts.isEmpty())
    }

    @Test
    fun `leaving a draft with text saves it and keeps it`() = runTest(dispatcher) {
        val api = FakeDraftsApi()
        val f = open(api, ComposeArgs(mode = ComposeMode.New))
        f.vm.onSubject("Keep me")
        f.store.clear()
        advanceUntilIdle()
        assertEquals("Keep me", api.drafts.getValue(100).subject)
        assertEquals(1, api.patches.size)
    }

    @Test
    fun `leaving an existing draft never deletes it`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.store.clear()
        advanceUntilIdle()
        assertTrue(api.drafts.containsKey(7))
        assertTrue(api.patches.isEmpty())
    }

    @Test
    fun `a pristine reply is dropped but one the user wrote in is kept`() = runTest(dispatcher) {
        val api = FakeDraftsApi()
        val untouched = open(api, ComposeArgs(mode = ComposeMode.Reply, sourceMessageId = 1))
        untouched.store.clear()
        val written = open(api, ComposeArgs(mode = ComposeMode.Reply, sourceMessageId = 2))
        written.vm.onBody("Thanks", "<p>Thanks</p>")
        written.store.clear()
        advanceUntilIdle()
        assertEquals(setOf(101L), api.drafts.keys)
    }

    @Test
    fun `rich editing in source view keeps the wire format html`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.setSourceView(true)
        f.vm.onBody("x", "<p>x</p>")
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(BodyFormat.Html, f.ready.bodyFormat)
        assertEquals(JsonPrimitive("html"), api.patches.single()["bodyFormat"])
    }

    @Test
    fun `content the rich editor cannot show opens in source view without changing its format`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing { copy(bodyHtml = "<table><tr><td>1</td></tr></table>") }) }
        val f = open(api, ComposeArgs(draftId = 7))
        assertTrue(f.ready.sourceView)
        assertEquals(BodyFormat.Rich, f.ready.bodyFormat)
    }

    @Test
    fun `rejecting a pending draft finishes with the reason`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing { copy(status = DraftStatus.Pending) }) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.reject("not now")
        advanceUntilIdle()
        assertEquals(ComposeUiState.Done, f.vm.state.value)
        assertEquals("REJECT 7 not now", api.calls.last())
    }

    @Test
    fun `deleting removes the draft and closes`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        f.vm.onSubject("typed")
        f.vm.delete()
        advanceUntilIdle()
        assertEquals(ComposeUiState.Done, f.vm.state.value)
        assertTrue(api.drafts.isEmpty())
        assertTrue(api.patches.isEmpty())
    }

    @Test
    fun `a failed save is reported and retried`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply { put(existing()) }
        val f = open(api, ComposeArgs(draftId = 7))
        api.failUpdate = httpError(500, "boom")
        f.vm.onSubject("x")
        advanceTimeBy(1_100)
        runCurrent()
        assertTrue(f.ready.save is SaveState.Failed)
        api.failUpdate = null
        f.vm.retrySave()
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(SaveState.Saved, f.ready.save)
        assertEquals(1, api.patches.size)
    }

    @Test
    fun `signatures load after the form and apply per mailbox`() = runTest(dispatcher) {
        val api = FakeDraftsApi().apply {
            put(existing())
            signatures =
                listOf(
                    app.damail.android.core.model.AccountSignature(1, "<p>Sig</p>"),
                    app.damail.android.core.model.AccountSignature(2, " "),
                )
        }
        val f = open(api, ComposeArgs(draftId = 7))
        advanceUntilIdle()
        assertEquals("<p>Sig</p>", f.ready.signature)
        assertEquals(setOf(1L), f.ready.signatures.keys)
    }

    private fun memorySource(name: String, size: Long = 3): UploadSource = object : UploadSource {
        override val name = name
        override val mimeType = "application/octet-stream"
        override val size = size

        override fun open(): Source = Buffer().writeUtf8("abc")
    }
}

package app.damail.android.feature.reader

import app.damail.android.core.model.AttachmentMeta
import app.damail.android.core.model.Folder
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.Insight
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.model.MessageAction
import app.damail.android.core.model.MessageSecurity
import app.damail.android.core.model.Risk
import app.damail.android.core.model.Translation
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.TranslateOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val reader = FakeReader()
    private val files = FakeFiles()
    private val events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 8)
    private val autoImages = MutableStateFlow(false)

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        files.dir = tmp.newFolder()
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(focus: Long? = null, reanalyzeTimeout: Long = 90_000) = ThreadViewModel(
        repo = reader,
        files = files,
        liveEvents = events,
        autoLoadImages = autoImages,
        threadId = "t1",
        focusMessageId = focus,
        now = { Instant.parse("2026-12-14T10:00:00Z") },
        reanalyzeTimeoutMillis = reanalyzeTimeout,
    )

    private fun TestScope.loaded(
        thread: app.damail.android.core.model.MailThread,
        focus: Long? = null,
        cached: Boolean = false,
    ): ThreadViewModel {
        if (cached) reader.cache.value = thread
        reader.network = thread
        val vm = vm(focus)
        advanceUntilIdle()
        return vm
    }

    @Test fun `opening shows the latest and every unread message expanded`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2, seen = false), message(3), message(4)))
        assertEquals(setOf(2L, 4L), vm.state.value.expanded)
        assertFalse(vm.state.value.loading)
    }

    @Test fun `a focused message is expanded too`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2), message(3)), focus = 1)
        assertEquals(setOf(1L, 3L), vm.state.value.expanded)
    }

    @Test fun `cached content shows before the network answers`() = kotlinx.coroutines.test.runTest(dispatcher) {
        reader.cache.value = thread(message(1))
        reader.network = thread(message(1), message(2))
        val vm = vm()
        runCurrent()
        // The network call is queued behind the cache emission on the same scheduler; either way no loading screen remains.
        assertNotNull(vm.state.value.thread)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.thread?.messages?.size)
    }

    @Test fun `opening marks unread messages as read once`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1, seen = false), message(2, seen = false), message(3)))
        assertEquals(listOf(Triple(listOf(1L, 2L), MessageAction.Read, null)), reader.acted)
        assertTrue(vm.state.value.thread!!.messages.all { it.seen })
        assertTrue(reader.stored.last().messages.all { it.seen })
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, reader.acted.size)
    }

    @Test fun `a failed mark-read is reported but keeps the thread`() = kotlinx.coroutines.test.runTest(dispatcher) {
        reader.actError = DamailException.Http(500, "boom")
        val vm = loaded(thread(message(1, seen = false)))
        assertNotNull(vm.state.value.notice?.error)
        assertEquals(R.string.reader_mark_read_failed, vm.state.value.notice?.res)
        assertEquals(1, vm.state.value.thread?.messages?.size)
    }

    @Test fun `no cache and no network shows the error, a missing thread shows not found`() = kotlinx.coroutines.test.runTest(dispatcher) {
        reader.refreshError = DamailException.Network(java.io.IOException("down"))
        val vm = vm()
        advanceUntilIdle()
        assertNull(vm.state.value.thread)
        assertNotNull(vm.state.value.error)
        assertFalse(vm.state.value.loading)

        reader.refreshError = DamailException.Http(404, null)
        vm.refresh()
        advanceUntilIdle()
        assertTrue(vm.state.value.notFound)
        assertNull(vm.state.value.error)
    }

    @Test fun `a failed refresh keeps cached content and tells the user`() = kotlinx.coroutines.test.runTest(dispatcher) {
        reader.cache.value = thread(message(1))
        reader.refreshError = DamailException.Network(java.io.IOException("down"))
        val vm = vm()
        advanceUntilIdle()
        assertNotNull(vm.state.value.thread)
        assertNull(vm.state.value.error)
        assertNotNull(vm.state.value.notice)
    }

    @Test fun `toggling expansion and showing originals only touch that message`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2)))
        vm.toggleExpanded(1)
        assertEquals(setOf(1L, 2L), vm.state.value.expanded)
        vm.toggleExpanded(2)
        assertEquals(setOf(1L), vm.state.value.expanded)
        vm.setAllExpanded(false)
        assertTrue(vm.state.value.expanded.isEmpty())
        vm.setAllExpanded(true)
        assertEquals(setOf(1L, 2L), vm.state.value.expanded)
        vm.toggleOriginal(2)
        assertEquals(setOf(2L), vm.state.value.showOriginal)
    }

    @Test fun `expand all is capped to the newest messages`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(*(1L..30L).map { message(it) }.toTypedArray()))
        vm.setAllExpanded(true)
        assertEquals((11L..30L).toSet(), vm.state.value.expanded)
    }

    @Test fun `flagging and unflagging act on that message only`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1, flagged = true), message(2)))
        vm.setStarred(2, true)
        runCurrent()
        assertEquals(Triple(listOf(2L), MessageAction.Star, null), reader.acted.last())
        assertTrue(vm.state.value.thread!!.messages.all { it.flagged })
        advanceUntilIdle()
        vm.setStarred(1, false)
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L), MessageAction.Unstar, null), reader.acted.last())
        assertEquals(listOf(false, true), vm.state.value.thread!!.messages.map { it.flagged })
    }

    @Test fun `a refused star is rolled back with a notice`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        reader.actError = DamailException.Http(403, "no")
        vm.setStarred(1, true)
        advanceUntilIdle()
        assertFalse(vm.state.value.thread!!.messages.single().flagged)
        assertNotNull(vm.state.value.notice?.error)
        assertFalse(vm.state.value.working)
    }

    @Test fun `archiving acts on inbox messages, reloads and closes the screen`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2, folder = "Archive", special = "\\Archive"), message(3)))
        val before = reader.refreshCount
        vm.archive()
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L, 3L), MessageAction.Archive, null), reader.acted.last())
        assertTrue(vm.state.value.leave)
        assertEquals(before + 1, reader.refreshCount)
    }

    @Test fun `a failed archive stays on the screen`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        reader.actError = DamailException.Http(502, "mail server")
        vm.archive()
        advanceUntilIdle()
        assertFalse(vm.state.value.leave)
        assertNotNull(vm.state.value.notice)
    }

    @Test fun `trash skips messages already in the trash and purge deletes only those`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2, folder = "Trash", special = "\\Trash")))
        vm.remove(vm.removal(Removal.Kind.Trash, null)!!)
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L), MessageAction.Trash, null), reader.acted.last())
        vm.remove(vm.removal(Removal.Kind.Purge, null)!!)
        advanceUntilIdle()
        assertEquals(Triple(listOf(2L), MessageAction.Delete, null), reader.acted.last())
    }

    @Test fun `moving sends the folder id for messages outside it`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2, folder = "Work", special = null)))
        vm.moveTo(Folder(id = 9, accountId = 1, path = "Work", name = "Work"))
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L), MessageAction.Move, 9L), reader.acted.last())
    }

    @Test fun `junk and not-junk pick the right messages`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2, folder = "Junk", special = "\\Junk")))
        vm.remove(vm.removal(Removal.Kind.Junk, null)!!)
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L), MessageAction.Junk, null), reader.acted.last())
        vm.notJunk()
        advanceUntilIdle()
        assertEquals(Triple(listOf(2L), MessageAction.Inbox, null), reader.acted.last())
    }

    @Test fun `marking unread patches that message and stays on the page`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2)))
        vm.setRead(1, false)
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L), MessageAction.Unread, null), reader.acted.last())
        assertEquals(listOf(false, true), vm.state.value.thread!!.messages.map { it.seen })
        assertFalse(vm.state.value.leave)
    }

    @Test fun `leaving after a delete keeps the message on screen, even when the conversation is gone`() =
        kotlinx.coroutines.test.runTest(dispatcher) {
            val vm = loaded(thread(message(1)))
            reader.refreshError = DamailException.Http(404, "gone")
            vm.remove(vm.removal(Removal.Kind.Trash, null)!!)
            advanceUntilIdle()
            assertTrue(vm.state.value.leave)
            assertFalse(vm.state.value.working)
            // "This email doesn't exist" must not flash while the page goes on to the next one.
            assertFalse(vm.state.value.notFound)
            assertNotNull(vm.state.value.thread)
        }

    @Test fun `message level delete closes only when it was the only message`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2)))
        vm.remove(vm.removal(Removal.Kind.Trash, 1)!!)
        advanceUntilIdle()
        assertFalse(vm.state.value.leave)
        val single = loaded(thread(message(5)))
        single.remove(single.removal(Removal.Kind.Trash, 5)!!)
        advanceUntilIdle()
        assertTrue(single.state.value.leave)
    }

    @Test fun `a question counts what it applies to and does nothing by itself`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val trashed = message(3, folder = "Trash", special = "\\Trash")
        val vm = loaded(thread(message(1), message(2), trashed))
        val all = vm.removal(Removal.Kind.Trash, null)
        assertEquals(Removal(Removal.Kind.Trash, listOf(1, 2), conversation = true), all)
        assertEquals(Removal(Removal.Kind.Junk, listOf(2)), vm.removal(Removal.Kind.Junk, 2))
        assertEquals(Removal(Removal.Kind.Purge, listOf(3)), vm.removal(Removal.Kind.Purge, 3))
        assertNull("already there", vm.removal(Removal.Kind.Trash, 3))
        assertNull("not in the conversation", vm.removal(Removal.Kind.Trash, 9))
        // A conversation of one is simply this mail.
        assertFalse(loaded(thread(message(5))).removal(Removal.Kind.Trash, null)!!.conversation)
        advanceUntilIdle()
        assertTrue(reader.acted.isEmpty())
    }

    @Test fun `what arrives while the question is open stays, and is still to be read here`() = kotlinx.coroutines.test.runTest(
        dispatcher,
    ) {
        val vm = loaded(thread(message(1), message(2)))
        val asked = vm.removal(Removal.Kind.Trash, null)!!
        reader.network = thread(message(1), message(2), message(3))
        vm.refresh()
        advanceUntilIdle()
        vm.remove(asked)
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L, 2L), MessageAction.Trash, null), reader.acted.last())
        assertFalse(vm.state.value.leave)
    }

    @Test fun `what is gone when the answer comes is left alone`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val trashed = message(2, folder = "Trash", special = "\\Trash")
        val vm = loaded(thread(message(1), trashed))
        val delete = vm.removal(Removal.Kind.Trash, 1)!!
        val purge = vm.removal(Removal.Kind.Purge, 2)!!
        // Meanwhile elsewhere: the first was deleted, the second taken out of Trash.
        reader.network = thread(message(2))
        vm.refresh()
        advanceUntilIdle()
        vm.remove(delete)
        vm.remove(purge)
        advanceUntilIdle()
        assertTrue(reader.acted.isEmpty())
        assertFalse(vm.state.value.working)
        assertFalse(vm.state.value.leave)
    }

    @Test fun `trash picked as a folder goes to that folder`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2)))
        val trash = Folder(id = 9, accountId = 1, path = "Trash", name = "Trash", specialUse = "\\Trash")
        assertEquals(Removal.Kind.Trash, trash.removal)
        assertEquals(Removal.Kind.Junk, trash.copy(specialUse = "\\Junk").removal)
        assertNull(trash.copy(specialUse = "\\Archive").removal)
        vm.remove(vm.removal(Removal.Kind.Trash, null, trash)!!)
        advanceUntilIdle()
        assertEquals(Triple(listOf(1L, 2L), MessageAction.Move, 9L), reader.acted.last())
        assertTrue(vm.state.value.leave)
    }

    @Test fun `dismissing a needs-reply flag updates the insight`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val insight = Insight(summary = "s", needsReply = true, createdAt = "t0")
        val vm = loaded(thread(message(1, insight = insight)))
        vm.setReplyDismissed(1, true)
        advanceUntilIdle()
        assertEquals(MessageAction.DismissNeedsReply, reader.acted.last().second)
        val patched = vm.state.value.thread!!.messages.single().insight!!
        assertFalse(patched.needsReply)
        assertTrue(patched.replyDismissed)
        vm.setReplyDismissed(1, false)
        advanceUntilIdle()
        assertTrue(vm.state.value.thread!!.messages.single().insight!!.needsReply)
    }

    @Test fun `after a gap in the events the open conversation refreshes`() = kotlinx.coroutines.test.runTest(dispatcher) {
        loaded(thread(message(1, account = 1)))
        val count = reader.refreshCount
        events.emit(LiveEvent.MessagesUpdated(accountId = LiveEvent.ANY_ACCOUNT, folderId = 0))
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(count + 1, reader.refreshCount)
    }

    @Test fun `live events for this threads mailbox refresh it, others do not`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1, account = 1)))
        val count = reader.refreshCount
        events.emit(LiveEvent.MessagesUpdated(accountId = 2, folderId = 1))
        advanceTimeBy(1_000)
        assertEquals(count, reader.refreshCount)
        events.emit(LiveEvent.MessagesUpdated(accountId = 1, folderId = 1))
        events.emit(LiveEvent.FollowUpsUpdated(accountId = 1))
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(count + 1, reader.refreshCount)
        events.emit(LiveEvent.Ready)
        advanceTimeBy(1_000)
        assertEquals(count + 1, reader.refreshCount)
        assertNotNull(vm.state.value.thread)
    }

    @Test fun `a new unread message arriving while open is expanded`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2)))
        reader.network = thread(message(1), message(2), message(3, seen = false))
        events.emit(LiveEvent.NewMessages(accountId = 1, folderId = 1, count = 1))
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(3L in vm.state.value.expanded)
        assertEquals(3, vm.state.value.thread!!.messages.size)
    }

    @Test fun `unchanged messages keep their instances across refreshes`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1), message(2)))
        val first = vm.state.value.thread!!.messages
        reader.network = thread(message(1), message(2).copy(flagged = true))
        vm.refresh()
        advanceUntilIdle()
        val second = vm.state.value.thread!!.messages
        assertTrue(first[0] === second[0])
        assertFalse(first[1] === second[1])
    }

    @Test fun `translation is stored on the message and clears show-original`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        vm.toggleOriginal(1)
        reader.translateOutcome = TranslateOutcome.Done(Translation("English", "Hi", "Hello"))
        vm.translate(1)
        advanceUntilIdle()
        assertEquals("Hello", vm.state.value.thread!!.messages.single().translation?.body)
        assertFalse(1L in vm.state.value.showOriginal)
        assertFalse(1L in vm.state.value.translating)
        assertEquals("Hello", reader.stored.last().messages.single().translation?.body)
    }

    @Test fun `a busy AI queue pauses translating until retry-after`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        reader.translateOutcome = TranslateOutcome.Busy(30, null)
        vm.translate(1)
        runCurrent()
        assertTrue(vm.state.value.translateCooldown)
        assertEquals(R.string.reader_translate_busy, vm.state.value.notice?.res)
        assertEquals(listOf<Any>(30), vm.state.value.notice?.args)
        vm.translate(1) // ignored while cooling down
        advanceTimeBy(29_000)
        assertTrue(vm.state.value.translateCooldown)
        advanceTimeBy(2_000)
        runCurrent()
        assertFalse(vm.state.value.translateCooldown)
        assertFalse(1L in vm.state.value.translating)
    }

    @Test fun `a translate failure is reported`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        reader.translateError = DamailException.Http(400, "AI is off")
        vm.translate(1)
        advanceUntilIdle()
        assertEquals("AI is off", vm.state.value.notice?.error?.message)
        assertTrue(vm.state.value.translating.isEmpty())
        assertFalse(vm.state.value.translateCooldown)
    }

    @Test fun `reanalyze finishes when the stored insight changes`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1, insight = Insight(summary = "old", createdAt = "t0"))))
        vm.reanalyze(1)
        runCurrent()
        assertEquals(listOf(1L), reader.reanalyzed)
        assertTrue(1L in vm.state.value.reanalyzing)
        reader.network = thread(message(1, insight = Insight(summary = "new", createdAt = "t1")))
        events.emit(LiveEvent.MessagesUpdated(1, 1))
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(vm.state.value.reanalyzing.isEmpty())
        assertEquals("new", vm.state.value.thread!!.messages.single().insight?.summary)
    }

    @Test fun `reanalyze gives up after the timeout`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1, insight = Insight(summary = "old", createdAt = "t0"))))
        vm.reanalyze(1)
        runCurrent()
        advanceTimeBy(100_000)
        runCurrent()
        assertTrue(vm.state.value.reanalyzing.isEmpty())
        assertEquals(R.string.reader_reanalyze_slow, vm.state.value.notice?.res)
    }

    @Test fun `labels apply at once and roll back when refused`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        val bills = LabelBrief(5, "Bills", color = "gold")
        reader.labelResult = listOf(bills)
        vm.setLabel(1, bills, add = true)
        advanceUntilIdle()
        assertEquals(listOf(bills), vm.state.value.thread!!.messages.single().labels)

        reader.labelError = DamailException.Http(404, "gone")
        vm.setLabel(1, bills, add = false)
        advanceUntilIdle()
        assertEquals(listOf(bills), vm.state.value.thread!!.messages.single().labels)
        assertNotNull(vm.state.value.notice?.error)
    }

    @Test fun `a chosen reminder time is sent as an iso time and kept inside what the server accepts`() =
        kotlinx.coroutines.test.runTest(dispatcher) {
            val vm = loaded(thread(message(1, folder = "Sent", special = "\\Sent")))
            reader.followUpResult = app.damail.android.core.model.FollowUpBrief(3, FollowUpStatus.Open, "2026-12-20T08:30:00.000Z")

            vm.remindAt(1, Instant.parse("2026-12-20T08:30:00Z"))
            advanceUntilIdle()
            assertEquals(1L to "2026-12-20T08:30:00Z", reader.remindCalls.last())

            // The clock says 10:00 on the 14th: a moment in the past is moved to the earliest one the server takes.
            vm.remindAt(1, Instant.parse("2026-12-01T08:00:00Z"))
            advanceUntilIdle()
            assertEquals(1L to "2026-12-14T10:05:00Z", reader.remindCalls.last())

            // And one beyond a year to the latest.
            vm.remindAt(1, Instant.parse("2030-01-01T00:00:00Z"))
            advanceUntilIdle()
            assertEquals(1L to "2027-12-13T10:00:00Z", reader.remindCalls.last())
            assertEquals(FollowUpStatus.Open, vm.state.value.thread!!.messages.single().followUp?.status)
        }

    @Test fun `follow-up reminders are sent as an iso time and reflected`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1, folder = "Sent", special = "\\Sent")))
        reader.followUpResult = app.damail.android.core.model.FollowUpBrief(3, FollowUpStatus.Open, "2026-12-17T10:00:00.000Z")
        vm.remindIn(1, 3)
        advanceUntilIdle()
        assertEquals(1L to "2026-12-17T10:00:00Z", reader.remindCalls.single())
        assertEquals(FollowUpStatus.Open, vm.state.value.thread!!.messages.single().followUp?.status)
        vm.stopWaiting(1)
        advanceUntilIdle()
        assertEquals(FollowUpStatus.Done, vm.state.value.thread!!.messages.single().followUp?.status)
        vm.clearFollowUp(1)
        advanceUntilIdle()
        assertNull(vm.state.value.thread!!.messages.single().followUp)
    }

    @Test fun `unsubscribing shows the server message and refreshes`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        val before = reader.refreshCount
        vm.unsubscribe(1)
        advanceUntilIdle()
        assertEquals("Unsubscribed", vm.state.value.notice?.text)
        assertEquals(before + 1, reader.refreshCount)
    }

    @Test fun `opening an attachment hands the file to the screen`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val att = AttachmentMeta(index = 0, filename = "report.pdf", contentType = "application/pdf", size = 10)
        val vm = loaded(thread(message(1, attachments = listOf(att))))
        vm.openAttachment(1, att)
        runCurrent()
        val action = vm.state.value.fileAction!!
        assertEquals("report.pdf", action.file.name)
        assertFalse(action.share)
        assertEquals(listOf(Triple(1L, 0, "report.pdf")), files.downloads)
        assertTrue(vm.state.value.downloading.isEmpty())
        vm.consumeFileAction(action.seq)
        assertNull(vm.state.value.fileAction)
        vm.shareAttachment(1, att)
        runCurrent()
        assertTrue(vm.state.value.fileAction!!.share)
    }

    @Test fun `saving an attachment reports the result`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val att = AttachmentMeta(index = 1, filename = "a.png", contentType = "image/png", size = 10)
        val vm = loaded(thread(message(1, attachments = listOf(att))))
        vm.saveAttachment(1, att)
        advanceUntilIdle()
        assertEquals(R.string.reader_saved, vm.state.value.notice?.res)
        assertEquals("image/png", files.saved.single().second)
        files.saveResult = false
        vm.saveAttachment(1, att)
        advanceUntilIdle()
        assertEquals(R.string.reader_save_failed, vm.state.value.notice?.res)
    }

    @Test fun `a failed download is reported and clears the progress`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val att = AttachmentMeta(index = 0, filename = "a.pdf", contentType = "application/pdf", size = 10)
        val vm = loaded(thread(message(1, attachments = listOf(att))))
        files.downloadError = DamailException.Http(404, null)
        vm.openAttachment(1, att)
        advanceUntilIdle()
        assertNotNull(vm.state.value.notice?.error)
        assertTrue(vm.state.value.downloading.isEmpty())
        assertNull(vm.state.value.fileAction)
    }

    @Test fun `remote images need a request, the setting allows them except for dangerous mail`() = kotlinx.coroutines.test.runTest(
        dispatcher,
    ) {
        val dangerous = message(2).copy(security = MessageSecurity(verdict = Risk.Dangerous))
        val vm = loaded(thread(message(1), dangerous))
        val state = { vm.state.value }
        assertFalse(state().loadsRemoteImages(message(1)))
        vm.allowImages(1)
        assertTrue(state().loadsRemoteImages(message(1)))
        autoImages.value = true
        runCurrent()
        assertTrue(state().loadsRemoteImages(message(7)))
        assertFalse(state().loadsRemoteImages(dangerous))
        vm.allowImages(2)
        assertTrue(state().loadsRemoteImages(dangerous))
    }

    @Test fun `pickers load once`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        reader.foldersResult =
            listOf(
                Folder(2, 1, "Work", "Work"),
                Folder(1, 1, "INBOX", "INBOX", specialUse = "\\Inbox"),
                Folder(3, 1, "Trash", "Trash", specialUse = "\\Trash"),
            )
        vm.loadFolders(1)
        advanceUntilIdle()
        assertEquals(listOf("INBOX", "Trash", "Work"), vm.state.value.folders[1]!!.map { it.path })
        vm.loadLabels()
        advanceUntilIdle()
        assertEquals(emptyList<Any>(), vm.state.value.labels)
    }

    @Test fun `pickers show what is cached at once and then what the server says`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        reader.foldersCached = listOf(Folder(1, 1, "INBOX", "INBOX"))
        reader.pickersError = DamailException.Http(500, "down")
        vm.loadFolders(1)
        advanceUntilIdle()
        assertEquals(listOf("INBOX"), vm.state.value.folders[1]!!.map { it.path })
        // There is something to pick from: no message about the refresh that failed.
        assertNull(vm.state.value.notice)

        reader.pickersError = null
        reader.foldersResult = listOf(Folder(1, 1, "INBOX", "INBOX"), Folder(2, 1, "Work", "Work"))
        vm.loadFolders(1)
        advanceUntilIdle()
        assertEquals(listOf("INBOX", "Work"), vm.state.value.folders[1]!!.map { it.path })
    }

    @Test fun `a picker with nothing to show says why, and asks again the next time`() = kotlinx.coroutines.test.runTest(dispatcher) {
        val vm = loaded(thread(message(1)))
        reader.pickersError = DamailException.Http(500, "down")
        vm.loadLabels()
        advanceUntilIdle()
        assertNotNull(vm.state.value.notice)
        assertNull(vm.state.value.labels)
        reader.pickersError = null
        vm.loadLabels()
        advanceUntilIdle()
        assertEquals(emptyList<Any>(), vm.state.value.labels)
    }

    @Test fun `old downloads are trimmed when the screen opens`() = kotlinx.coroutines.test.runTest(dispatcher) {
        loaded(thread(message(1)))
        assertEquals(1, files.trimmed)
    }
}

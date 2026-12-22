package app.damail.android.feature.mail.list

import app.damail.android.core.model.Folder
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.FakeThreadSource
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.thread
import app.damail.android.feature.mail.threads
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is asked before it is done, and what happens to the list and the server before and after the answer. */
class RowChangesTest {
    private val nav = MailNav(
        folders = listOf(
            Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox"),
            Folder(11, 1, "Projects", "Projects"),
            Folder(12, 1, "Trash", "Trash", specialUse = "\\Trash"),
            Folder(13, 1, "Junk", "Junk", specialUse = "\\Junk"),
            Folder(14, 1, "Archive", "Archive", specialUse = "\\Archive"),
        ),
    )
    private val source = FakeThreadSource().apply { pages[null] = ThreadPage(threads(4), null) }

    private fun TestScope.changes(source: FakeThreadSource): Pair<ThreadListController, RowChanges> {
        val c = ThreadListController(source, this, MailFilter(), reconcileDelayMillis = 100)
        advanceUntilIdle()
        return c to RowChanges(c) { nav }
    }

    private fun ThreadListController.ids() = state.value.items.map { it.threadId }

    private fun FakeThreadSource.untouched() = batches.isEmpty() && junked.isEmpty() && moves.isEmpty()

    @Test fun `deleting and junk are asked, everything that is taken back in passing is not`() {
        val asked = RowAction.entries.associateWith { questionFor(RowChange.Act(it, setOf("t1")), nav) }.filterValues { it != null }
        assertEquals(
            mapOf(
                RowAction.Trash to Question.Delete,
                RowAction.Delete to Question.DeleteForever,
                RowAction.Junk to Question.Junk,
            ),
            asked,
        )
    }

    @Test fun `a folder asks what it is for`() {
        val asked = (nav.folders.map { it.id } + 99).associateWith { questionFor(RowChange.Move(it, setOf("t1")), nav) }
        assertEquals(mapOf(10L to null, 11L to null, 12L to Question.Delete, 13L to Question.Junk, 14L to null, 99L to null), asked)
    }

    @Test fun `nothing happens before the answer, and no leaves everything as it was`() = runTest {
        val (c, changes) = changes(source)
        c.toggleSelect("t1")
        c.toggleSelect("t3")
        val before = c.state.value
        changes.act(RowAction.Trash)
        advanceUntilIdle()
        assertEquals(Question.Delete, changes.pending.value?.question)
        assertEquals(listOf("t1", "t3"), changes.pending.value?.rows?.map { it.threadId })
        assertEquals(before, c.state.value)
        changes.dismiss()
        advanceUntilIdle()
        assertNull(changes.pending.value)
        assertEquals(before, c.state.value)
        assertTrue(source.untouched())
    }

    @Test fun `yes runs it once and ends the selection`() = runTest {
        val (c, changes) = changes(source)
        c.toggleSelect("t1")
        c.toggleSelect("t3")
        changes.act(RowAction.Trash)
        changes.confirm()
        changes.confirm()
        assertNull(changes.pending.value)
        assertEquals(listOf("t2", "t4"), c.ids())
        assertTrue(!c.state.value.selecting)
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1", "t3") to ThreadAction.Trash), source.batches)
    }

    @Test fun `what is not asked runs at once`() = runTest {
        val (c, changes) = changes(source)
        changes.act(RowAction.Archive, setOf("t1"))
        changes.move(11, setOf("t2"))
        assertNull(changes.pending.value)
        assertEquals(listOf("t3", "t4"), c.ids())
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1") to ThreadAction.Archive), source.batches)
        assertEquals(listOf(listOf("t2") to 11L), source.moves)
    }

    @Test fun `moving to trash waits as well and still goes to that folder`() = runTest {
        val (c, changes) = changes(source)
        changes.move(12, setOf("t2"))
        advanceUntilIdle()
        assertEquals(Question.Delete, changes.pending.value?.question)
        assertTrue(source.untouched())
        changes.confirm()
        assertEquals(listOf("t1", "t3", "t4"), c.ids())
        advanceUntilIdle()
        assertEquals(listOf(listOf("t2") to 12L), source.moves)
    }

    @Test fun `copies in other mailboxes go along but do not count`() = runTest {
        source.pages[null] = ThreadPage(listOf(thread("t1", copies = listOf("t1-copy")), thread("t2")), null)
        val (_, changes) = changes(source)
        changes.act(RowAction.Trash, setOf("t1"))
        assertEquals(1, changes.pending.value?.rows?.size)
        changes.confirm()
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1", "t1-copy") to ThreadAction.Trash), source.batches)
    }

    /** Read on another device in a list of unread mail, or put into another category by the analysis. */
    @Test fun `mail that leaves the list during the question is deleted all the same`() = runTest {
        source.pages[null] = ThreadPage(listOf(thread("t1", copies = listOf("t1-copy")), thread("t2"), thread("t3")), null)
        val (c, changes) = changes(source)
        c.toggleSelect("t1")
        c.toggleSelect("t2")
        changes.act(RowAction.Trash)
        source.pages[null] = ThreadPage(listOf(thread("t2"), thread("t3")), null)
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertEquals(listOf("t2", "t3"), c.ids())
        assertEquals("the question still says two", 2, changes.pending.value?.rows?.size)
        changes.confirm()
        assertEquals(listOf("t3"), c.ids())
        advanceUntilIdle()
        assertEquals(setOf("t1", "t1-copy", "t2"), source.batches.single().first.toSet())
    }

    @Test fun `a list that lost all of them still sends the answer`() = runTest {
        val (c, changes) = changes(source)
        changes.act(RowAction.Junk, setOf("t1"))
        source.pages[null] = ThreadPage(threads(3, from = 2), null)
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        changes.confirm()
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1")), source.junked)
        assertEquals(listOf("t2", "t3", "t4"), c.ids())
    }

    @Test fun `there is nothing to ask about rows that are gone already`() = runTest {
        val (_, changes) = changes(source)
        changes.act(RowAction.Trash, setOf("t9"))
        changes.act(RowAction.Trash)
        assertNull(changes.pending.value)
    }

    @Test fun `a second question does not take the place of the first`() = runTest {
        val (_, changes) = changes(source)
        changes.act(RowAction.Trash, setOf("t1"))
        changes.act(RowAction.Trash, setOf("t2"))
        assertEquals(listOf("t1"), changes.pending.value?.rows?.map { it.threadId })
    }
}

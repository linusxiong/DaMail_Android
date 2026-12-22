package app.damail.android.feature.mail.list

import app.cash.turbine.test
import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.DamailException
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.FakeThreadSource
import app.damail.android.feature.mail.thread
import app.damail.android.feature.mail.threads
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadListControllerTest {
    private fun TestScope.controller(source: FakeThreadSource, filter: MailFilter = MailFilter()) =
        ThreadListController(source, this, filter, reconcileDelayMillis = 100)

    private val page1 = threads(3)

    @Test
    fun `cached first page shows at once and the network page replaces it`() = runTest {
        val source = FakeThreadSource()
        source.cached = ThreadPage(threads(2), "cursor-cached")
        source.pages[null] = ThreadPage(page1, null)
        val c = controller(source)
        assertEquals(ListPhase.Loading, c.state.value.phase)
        advanceUntilIdle()
        assertEquals(page1, c.state.value.items)
        assertEquals(ListPhase.Ready, c.state.value.phase)
        assertNull(c.state.value.nextCursor)
        assertEquals("inbox", source.pageRequests.single().first.view)
    }

    @Test
    fun `first load without cache fails into the error phase, cached rows survive a failure`() = runTest {
        val failing = FakeThreadSource().apply { pageFailure = DamailException.Network(java.io.IOException("offline")) }
        val c = controller(failing)
        advanceUntilIdle()
        assertEquals(ListPhase.Failed, c.state.value.phase)
        assertTrue(c.state.value.error is DamailException.Network)

        val offline = FakeThreadSource().apply {
            cached = ThreadPage(page1, null)
            pageFailure = DamailException.Network(java.io.IOException("offline"))
        }
        val c2 = controller(offline)
        advanceUntilIdle()
        assertEquals(ListPhase.Ready, c2.state.value.phase)
        assertEquals(page1, c2.state.value.items)
    }

    @Test
    fun `load more appends the next page once and drops duplicates`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(threads(3), "c1")
        source.pages["c1"] = ThreadPage(threads(3, from = 3), null) // t3 is on both pages
        val c = controller(source)
        advanceUntilIdle()
        c.loadMore()
        c.loadMore() // second call while the first is running must not fetch again
        advanceUntilIdle()
        assertEquals(listOf("t1", "t2", "t3", "t4", "t5"), c.state.value.items.map { it.threadId })
        assertNull(c.state.value.nextCursor)
        assertEquals(listOf(null, "c1"), source.pageRequests.map { it.second })
        c.loadMore()
        advanceUntilIdle()
        assertEquals(2, source.pageRequests.size)
    }

    @Test
    fun `a failed load more waits for an explicit retry`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(threads(3), "c1")
        source.pages["c1"] = ThreadPage(threads(2, from = 4), null)
        val c = controller(source)
        advanceUntilIdle()
        source.pageFailure = DamailException.Network(java.io.IOException("x"))
        c.loadMore()
        advanceUntilIdle()
        assertTrue(c.state.value.loadMoreFailed)
        assertFalse(c.state.value.loadingMore)
        c.loadMore()
        advanceUntilIdle()
        assertEquals(2, source.pageRequests.size)
        source.pageFailure = null
        c.retryLoadMore()
        advanceUntilIdle()
        assertEquals(5, c.state.value.items.size)
        assertFalse(c.state.value.loadMoreFailed)
    }

    @Test
    fun `refresh keeps pages loaded further down and unchanged rows keep their instance`() = runTest {
        val source = FakeThreadSource()
        val all = threads(6)
        source.pages[null] = ThreadPage(all.take(3), "c1")
        source.pages["c1"] = ThreadPage(all.drop(3), "c2")
        val c = controller(source)
        advanceUntilIdle()
        c.loadMore()
        advanceUntilIdle()
        val before = c.state.value.items
        assertEquals(6, before.size)

        // A new mail arrives: page 1 now starts with it and pushes t3 onto the second page on the server.
        val fresh = thread("tNew", lastDate = "2026-12-14T23:59:59.000Z", latestId = 5000)
        source.pages[null] = ThreadPage(listOf(fresh) + all.take(2), "c1b")
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        val after = c.state.value
        assertEquals(listOf("tNew", "t1", "t2", "t3", "t4", "t5", "t6"), after.items.map { it.threadId })
        assertSame(before[0], after.items[1]) // t1 unchanged: same instance, no recomposition
        assertEquals("c2", after.nextCursor) // the old continuation stays valid
    }

    @Test
    fun `refresh of a short list replaces it and removes rows that are gone`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(threads(3), null)
        val c = controller(source)
        advanceUntilIdle()
        c.toggleSelect("t3")
        source.pages[null] = ThreadPage(threads(2), null)
        c.refresh()
        assertTrue(c.state.value.refreshing)
        advanceUntilIdle()
        assertFalse(c.state.value.refreshing)
        assertEquals(listOf("t1", "t2"), c.state.value.items.map { it.threadId })
        assertTrue(c.state.value.selected.isEmpty())
    }

    @Test
    fun `a user refresh that fails reports it and keeps the rows`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(page1, null)
        val c = controller(source)
        advanceUntilIdle()
        source.pageFailure = DamailException.Http(500, "boom")
        c.events.test {
            c.refresh()
            advanceUntilIdle()
            assertTrue((awaitItem() as ListEvent.Failed).error is DamailException.Http)
        }
        assertEquals(page1, c.state.value.items)
        assertFalse(c.state.value.refreshing)
    }

    @Test
    fun `a refresh requested while one is running goes again afterwards`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(threads(2), null)
        val c = controller(source)
        advanceUntilIdle()
        c.refresh(userInitiated = false)
        c.refresh(userInitiated = false) // arrives while the first request is still in flight
        advanceUntilIdle()
        assertEquals(3, source.pageRequests.size) // initial load, the refresh, and one follow-up
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertEquals(4, source.pageRequests.size)
    }

    @Test
    fun `selection toggles, selects all and clears`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(page1, null)
        val c = controller(source)
        advanceUntilIdle()
        c.toggleSelect("t1")
        assertTrue(c.state.value.selecting)
        c.toggleSelect("t1")
        assertTrue(c.state.value.selecting) // multi-select stays on until it is left
        c.selectAll()
        assertEquals(setOf("t1", "t2", "t3"), c.state.value.selected)
        c.clearSelection()
        assertTrue(c.state.value.selected.isEmpty())
        assertFalse(c.state.value.selecting)
    }

    @Test
    fun `archive removes rows at once and sends merged copies with the action`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(listOf(thread("t1", copies = listOf("t1-copy")), thread("t2"), thread("t3")), null)
        val c = controller(source)
        advanceUntilIdle()
        source.pages[null] = ThreadPage(listOf(thread("t2")), null) // what the server has once the archive went through
        c.toggleSelect("t1")
        c.toggleSelect("t3")
        c.act(RowAction.Archive)
        // optimistic: gone before the server answered
        assertEquals(listOf("t2"), c.state.value.items.map { it.threadId })
        assertTrue(c.state.value.selected.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1", "t1-copy", "t3") to ThreadAction.Archive), source.batches)
        // the cache is rewritten with the new first page, counters reload, and the list reconciles with the server
        assertEquals(listOf("t2"), source.cachedWrites.last().second.items.map { it.threadId })
        assertTrue(source.navRefreshes > 0)
        assertEquals(2, source.pageRequests.size)
        assertEquals(listOf("t2"), c.state.value.items.map { it.threadId })
    }

    @Test
    fun `a failed batch rolls the rows back and reports the failure`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(page1, "c1")
        val c = controller(source)
        advanceUntilIdle()
        source.batchFailure = DamailException.Http(409, "conflict")
        c.events.test {
            c.act(RowAction.Trash, setOf("t2"))
            assertEquals(listOf("t1", "t3"), c.state.value.items.map { it.threadId })
            advanceUntilIdle()
            assertEquals("conflict", ((awaitItem() as ListEvent.Failed).error as DamailException.Http).message)
        }
        assertEquals(page1, c.state.value.items)
        assertEquals("c1", c.state.value.nextCursor)
    }

    @Test
    fun `flag actions change rows in place`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(listOf(thread("t1", unread = true), thread("t2", flagged = true)), null)
        val c = controller(source)
        advanceUntilIdle()
        c.act(RowAction.Read, setOf("t1"))
        c.act(RowAction.Unstar, setOf("t2"))
        assertEquals(listOf(false, false), c.state.value.items.map { it.unread })
        assertEquals(listOf(false, false), c.state.value.items.map { it.flagged })
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1") to ThreadAction.Read, listOf("t2") to ThreadAction.Unstar), source.batches)
        assertEquals(1, source.pageRequests.size) // no reconcile for flag changes
    }

    @Test
    fun `junk goes through the message endpoint and leaves the list`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(page1, null)
        val c = controller(source)
        advanceUntilIdle()
        source.pages[null] = ThreadPage(page1.drop(1), null)
        c.act(RowAction.Junk, setOf("t1"))
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1")), source.junked)
        assertTrue(source.batches.isEmpty())
        assertEquals(listOf("t2", "t3"), c.state.value.items.map { it.threadId })
    }

    @Test
    fun `dismissing needs-reply updates the row and restoring brings it back`() = runTest {
        val needs = thread("t1").copy(hasNeedsReply = true, insight = InsightBrief(category = "work", needsReply = true))
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(listOf(needs), null)
        val c = controller(source)
        advanceUntilIdle()
        c.act(RowAction.DismissNeedsReply, setOf("t1"))
        with(c.state.value.items.single()) {
            assertFalse(hasNeedsReply)
            assertTrue(hasReplyDismissed)
            assertFalse(insight!!.needsReply)
        }
        c.act(RowAction.RestoreNeedsReply, setOf("t1"))
        with(c.state.value.items.single()) {
            assertTrue(hasNeedsReply)
            assertFalse(hasReplyDismissed)
        }
    }

    @Test
    fun `mark all read clears the unread marks and reports the count`() = runTest {
        val source = FakeThreadSource()
        source.markReadCount = 7
        source.pages[null] = ThreadPage(threads(2, unread = true), null)
        val c = controller(source)
        advanceUntilIdle()
        source.pages[null] = ThreadPage(threads(2), null) // the server's view after marking
        c.events.test {
            c.markAllRead()
            advanceUntilIdle()
            assertEquals(ListEvent.MarkedRead(7), awaitItem())
        }
        assertTrue(c.state.value.items.none { it.unread })
    }

    @Test
    fun `switching the filter starts a fresh list and ignores late answers`() = runTest {
        val source = FakeThreadSource()
        source.pages[null] = ThreadPage(page1, null)
        val c = controller(source)
        c.setFilter(MailFilter(view = app.damail.android.core.model.MailView.Starred))
        c.setFilter(MailFilter(view = app.damail.android.core.model.MailView.Starred)) // same: no reload
        advanceUntilIdle()
        assertEquals(listOf("starred"), source.pageRequests.map { it.first.view }.distinct())
        assertEquals("starred", source.pageRequests.last().first.view)
        assertEquals(page1, c.state.value.items)
        c.setUnreadOnly(true)
        advanceUntilIdle()
        assertEquals("is:unread", source.pageRequests.last().first.q)
    }
}

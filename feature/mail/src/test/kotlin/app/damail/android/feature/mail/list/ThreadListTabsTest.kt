package app.damail.android.feature.mail.list

import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.network.DamailException
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.FakeThreadSource
import app.damail.android.feature.mail.data.PAGE_SIZE
import app.damail.android.feature.mail.data.ThreadQuery
import app.damail.android.feature.mail.threads
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** An inbox split into tabs: what "Primary" reads, when it stops, and what happens to the other tabs meanwhile. */
@OptIn(ExperimentalCoroutinesApi::class)
class ThreadListTabsTest {
    private val source = FakeThreadSource()

    private fun TestScope.primary() = ThreadListController(source, this, MailFilter(), reconcileDelayMillis = 100, autoLoad = false).also {
        it.start(InboxTab.Primary)
        advanceUntilIdle()
    }

    private fun ThreadSummary.sorted(category: String) = copy(insight = InsightBrief(category = category))

    /** Pages of ten: `keep(i)` says whether row i (1 = newest) belongs to Primary. Cursors are "p1", "p2", … */
    private fun mailbox(pages: Int, keep: (Int) -> Boolean) {
        val rows = threads(pages * 10).mapIndexed { i, t -> if (keep(i + 1)) t else t.sorted("marketing") }
        rows.chunked(10).forEachIndexed { i, page ->
            source.pages[if (i == 0) null else "p$i"] = ThreadPage(page, "p${i + 1}".takeIf { i < pages - 1 })
        }
    }

    private val ThreadListController.ids get() = state.value.items.map { it.threadId }

    @Test
    fun `primary reads on until there is a screen of rows`() = runTest {
        mailbox(pages = 9) { it % 5 == 0 } // two rows a page
        val c = primary()
        assertEquals(14, c.state.value.items.size) // 2 of the first page, then until twelve more were found
        assertEquals(7, source.pageRequests.size)
        assertFalse(c.state.value.loadingMore)
        assertFalse(c.state.value.paused)
        assertTrue(c.state.value.loadsMoreByItself)
        c.loadMore()
        advanceUntilIdle()
        assertEquals(18, c.state.value.items.size)
        assertNull(c.state.value.nextCursor)
    }

    @Test
    fun `a first page full of primary mail needs no second one`() = runTest {
        mailbox(pages = 3) { true }
        source.pages[null] = ThreadPage(threads(20), "p2")
        val c = primary()
        assertEquals(1, source.pageRequests.size)
        assertEquals("p2", c.state.value.nextCursor)
    }

    @Test
    fun `five pages in a row without a row stop the reading until the user scrolls on`() = runTest {
        mailbox(pages = 20) { it == 1 || it == 95 }
        val c = primary()
        // The first page had one row; pages 2 to 6 had none.
        assertEquals(6, source.pageRequests.size)
        assertEquals(listOf("t1"), c.ids)
        assertTrue(c.state.value.paused)
        assertFalse(c.state.value.loadsMoreByItself)
        assertNotNull(c.state.value.nextCursor)

        c.loadMore() // 7, 8, 9, 10 (has t95), then five empty ones
        assertTrue(c.state.value.loadingMore)
        assertFalse(c.state.value.paused)
        advanceUntilIdle()
        assertEquals(15, source.pageRequests.size)
        assertEquals(listOf("t1", "t95"), c.ids)
        assertTrue(c.state.value.paused)
    }

    @Test
    fun `an inbox without primary mail pauses with nothing to show, and is only empty at its end`() = runTest {
        mailbox(pages = 7) { false }
        val c = primary()
        assertTrue(c.state.value.items.isEmpty())
        assertTrue(c.state.value.paused)
        assertNotNull(c.state.value.nextCursor)
        c.loadMore()
        advanceUntilIdle()
        assertNull(c.state.value.nextCursor)
        assertFalse(c.state.value.paused)
        assertTrue(c.state.value.items.isEmpty())
        assertEquals(7, source.pageRequests.size)
    }

    @Test
    fun `a page that fails on the way keeps what was found and goes on after a retry`() = runTest {
        mailbox(pages = 4) { it == 1 || it == 35 }
        source.failAt = "p2"
        val c = primary()
        assertTrue(c.state.value.loadMoreFailed)
        assertEquals(listOf("t1"), c.ids)
        source.failAt = null
        c.retryLoadMore()
        advanceUntilIdle()
        assertEquals(listOf("t1", "t35"), c.ids)
        assertEquals(1, source.pageRequests.count { it.second == "p1" }) // read once
    }

    @Test
    fun `a refresh is the truth for the first page only, also where that page keeps few rows`() = runTest {
        mailbox(pages = 3) { it in setOf(2, 8, 15, 25) }
        val c = primary()
        val before = c.state.value
        assertEquals(listOf("t2", "t8", "t15", "t25"), c.ids)
        assertNull(before.nextCursor)

        // On the server: t2 was archived, t8 turned out to be marketing, t5 has not been sorted after all.
        val first = threads(11).filterNot { it.threadId == "t2" }.map { if (it.threadId == "t5") it else it.sorted("marketing") }
        source.pages[null] = ThreadPage(first, "p1b")
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertEquals(listOf("t5", "t15", "t25"), c.ids)
        assertSame(before.items[2], c.state.value.items[1])
    }

    @Test
    fun `an old conversation with a new promotion leaves primary even from further down`() = runTest {
        mailbox(pages = 3) { it in setOf(1, 25) }
        val c = primary()
        assertEquals(listOf("t1", "t25"), c.ids)
        val again = threads(25).last().copy(lastDate = "2026-12-14T23:59:59.000Z", latestMessageId = 5000).sorted("marketing")
        source.pages[null] = ThreadPage(listOf(again) + threads(9).map { if (it.threadId == "t1") it else it.sorted("marketing") }, "p1b")
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertEquals(listOf("t1"), c.ids)
    }

    @Test
    fun `primary is cached by itself once it is filled`() = runTest {
        mailbox(pages = 9) { it % 5 == 0 }
        primary()
        val (query, page) = source.cachedWrites.last()
        assertEquals(InboxTab.Primary.without, query.without)
        assertEquals(14, page.items.size)
        assertEquals("p7", page.nextCursor)
    }

    @Test
    fun `a long primary list is cached without a way on rather than with a wrong one`() = runTest {
        source.pages[null] = ThreadPage(threads(PAGE_SIZE), "p1")
        source.pages["p1"] = ThreadPage(threads(20, from = PAGE_SIZE + 1), "p2")
        val c = primary()
        c.loadMore()
        advanceUntilIdle()
        val page = source.cachedWrites.last().second
        assertEquals(PAGE_SIZE, page.items.size)
        assertNull(page.nextCursor)
    }

    // ---- switching ----

    /** The server's view of an inbox with four rows. */
    private fun server(rows: List<ThreadSummary>) {
        source.answer = { query: ThreadQuery, _ ->
            val q = query.q.orEmpty()
            val asked = Regex("category:(\\S+)").findAll(q).map { it.groupValues[1] }.toSet()
            ThreadPage(rows.filter { (asked.isEmpty() || it.insight?.category in asked) && ("is:unread" !in q || it.unread) }, null)
        }
    }

    private val mixed =
        threads(4, unread = true).let { listOf(it[0], it[1].sorted("marketing"), it[2].sorted("finance"), it[3].sorted("work")) }

    @Test
    fun `each tab shows its own mail and a tab that was open before is there at once`() = runTest {
        server(mixed)
        val c = primary()
        assertEquals(listOf("t1", "t4"), c.ids)
        c.setTab(InboxTab.Promotions)
        assertEquals(ListPhase.Loading, c.state.value.phase)
        advanceUntilIdle()
        assertEquals(listOf("t2"), c.ids)
        c.setTab(InboxTab.Primary)
        assertEquals(listOf("t1", "t4"), c.ids) // no loading in between
        val requests = source.pageRequests.size
        advanceUntilIdle()
        assertEquals(requests + 1, source.pageRequests.size) // but read again
        assertNull(source.pageRequests.last().first.q)
    }

    @Test
    fun `primary starts from the whole inbox when that has been read`() = runTest {
        server(mixed)
        val c = primary()
        c.setTab(InboxTab.All)
        advanceUntilIdle()
        c.setUnreadOnly(true)
        advanceUntilIdle()
        assertEquals(4, c.state.value.items.size)
        c.setTab(InboxTab.Primary) // never shown with the unread filter
        assertEquals(ListPhase.Ready, c.state.value.phase)
        assertEquals(listOf("t1", "t4"), c.ids)
        assertTrue(c.state.value.unreadOnly)
    }

    @Test
    fun `the unread filter starts from the unread rows that are there, and turning it off from all of them`() = runTest {
        val rows = mixed.mapIndexed { i, t -> if (i == 0) t.copy(unread = false) else t }
        server(rows + threads(2, from = 5, unread = true))
        val c = primary()
        assertEquals(listOf("t1", "t4", "t5", "t6"), c.ids)
        c.setUnreadOnly(true)
        assertEquals(ListPhase.Ready, c.state.value.phase)
        assertEquals(listOf("t4", "t5", "t6"), c.ids)
        assertFalse("not known to be all", c.state.value.settled)
        assertFalse(c.state.value.loadsMoreByItself)
        server(rows.drop(1) + threads(4, from = 5, unread = true).drop(1)) // t5 has been read elsewhere, t7 and t8 are new
        advanceUntilIdle()
        assertEquals(listOf("t4", "t6", "t7", "t8"), c.ids)
        assertTrue(c.state.value.settled)
        c.setUnreadOnly(false)
        assertEquals(listOf("t1", "t4", "t5", "t6"), c.ids)
        advanceUntilIdle()
    }

    @Test
    fun `without an unread row among the loaded ones the filter has to ask`() = runTest {
        server(threads(3))
        val c = primary()
        c.setUnreadOnly(true)
        assertEquals(ListPhase.Loading, c.state.value.phase)
        advanceUntilIdle()
        assertEquals(ListPhase.Ready, c.state.value.phase)
        assertTrue(c.state.value.items.isEmpty())
    }

    @Test
    fun `a new tab only waits visibly once the device has no copy of it`() = runTest {
        server(mixed)
        val c = primary()
        val seen = mutableListOf<ThreadListState>()
        val watch = launch(UnconfinedTestDispatcher(testScheduler)) { c.state.collect { seen += it } }
        c.setTab(InboxTab.Promotions)
        advanceUntilIdle()
        watch.cancel()
        val tab = seen.filter { it.tab == InboxTab.Promotions }
        assertFalse("the first look: ${tab.first()}", tab.first().lookedUp)
        assertTrue(tab.any { it.phase == ListPhase.Loading && it.lookedUp })

        source.cached = ThreadPage(mixed.take(1), null)
        seen.clear()
        val again = launch(UnconfinedTestDispatcher(testScheduler)) { c.state.collect { seen += it } }
        c.setTab(InboxTab.Transactions)
        advanceUntilIdle()
        again.cancel()
        assertTrue("no wait with a copy", seen.none { it.tab == InboxTab.Transactions && it.phase == ListPhase.Loading && it.lookedUp })
    }

    @Test
    fun `an action reaches the tabs that are not shown`() = runTest {
        server(mixed)
        val c = primary()
        c.setTab(InboxTab.All)
        advanceUntilIdle()
        server(mixed.drop(1))
        c.act(RowAction.Archive, setOf("t1"))
        c.act(RowAction.Read, setOf("t4"))
        c.setTab(InboxTab.Primary)
        assertEquals(listOf("t4"), c.ids)
        assertFalse(c.state.value.items.single().unread)
        advanceUntilIdle()
        assertEquals(listOf(ThreadAction.Archive, ThreadAction.Read), source.batches.map { it.second })
    }

    @Test
    fun `a refused action does not leave its effect in the other tabs`() = runTest {
        server(mixed)
        val c = primary()
        c.setTab(InboxTab.All)
        advanceUntilIdle()
        source.batchFailure = DamailException.Http(409, "conflict")
        c.act(RowAction.Archive, setOf("t1"))
        advanceUntilIdle()
        assertEquals(4, c.state.value.items.size)
        c.setTab(InboxTab.Primary)
        advanceUntilIdle()
        assertEquals(listOf("t1", "t4"), c.ids)
    }

    @Test
    fun `an answer for the tab that was left is dropped`() = runTest {
        server(mixed)
        val c = ThreadListController(source, this, MailFilter(), autoLoad = false)
        c.start(InboxTab.Primary)
        c.setTab(InboxTab.Transactions)
        advanceUntilIdle()
        assertEquals(InboxTab.Transactions, c.state.value.tab)
        assertEquals(listOf("t3"), c.ids)
    }

    @Test
    fun `mark all read is for the shown tab`() = runTest {
        server(mixed)
        val c = primary()
        source.markReadCount = 2
        c.markAllRead()
        advanceUntilIdle()
        assertEquals(InboxTab.Primary.without, source.markReads.single().without)
    }

    @Test
    fun `moving removes the row, asks for the folder and rolls back when refused`() = runTest {
        server(mixed)
        val c = primary()
        server(mixed.drop(1))
        c.move(setOf("t1"), folderId = 11)
        assertEquals(listOf("t4"), c.ids)
        advanceUntilIdle()
        assertEquals(listOf(listOf("t1") to 11L), source.moves)
        source.batchFailure = DamailException.Http(409, "conflict")
        c.move(setOf("t4"), folderId = 11)
        assertTrue(c.ids.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf("t4"), c.ids)
    }

    @Test
    fun `multi-select stays on without a selection until it is left`() = runTest {
        server(mixed)
        val c = primary()
        c.startSelecting()
        assertTrue(c.state.value.selecting)
        c.selectAll()
        assertEquals(2, c.state.value.selected.size)
        c.selectNone()
        assertTrue(c.state.value.selecting)
        assertTrue(c.state.value.selected.isEmpty())
        c.toggleSelect("t1")
        c.act(RowAction.Read)
        assertFalse(c.state.value.selecting)
        advanceUntilIdle()
    }
}

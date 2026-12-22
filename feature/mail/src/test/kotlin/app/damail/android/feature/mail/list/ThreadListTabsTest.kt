package app.damail.android.feature.mail.list

import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.TAB_PROMOTIONS
import app.damail.android.core.data.settings.TAB_TRANSACTIONS
import app.damail.android.core.data.settings.withTab
import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.Label
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.network.DamailException
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.FakeInbox
import app.damail.android.feature.mail.FakeMail
import app.damail.android.feature.mail.FakeThreadSource
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.PAGE_SIZE
import app.damail.android.feature.mail.threads
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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
    private val tabs = inboxTabs(DefaultInboxTabs, emptyList())
    private val primary = tabs.first()
    private val transactions = tabs.first { it.id == TAB_TRANSACTIONS }
    private val promotions = tabs.first { it.id == TAB_PROMOTIONS }

    private fun TestScope.primary() = ThreadListController(source, this, MailFilter(), reconcileDelayMillis = 100, autoLoad = false).also {
        it.start(primary)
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
        assertEquals(primary.rules, query.rules)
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
        source.answer = { search, _, _ ->
            val q = search.orEmpty()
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
        c.setTab(promotions)
        assertEquals(ListPhase.Loading, c.state.value.phase)
        advanceUntilIdle()
        assertEquals(listOf("t2"), c.ids)
        c.setTab(primary)
        assertEquals(listOf("t1", "t4"), c.ids) // no loading in between
        val requests = source.pageRequests.size
        advanceUntilIdle()
        assertEquals(requests + 1, source.pageRequests.size) // but read again
        assertNull(source.searches.last())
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
        c.setTab(primary) // never shown with the unread filter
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
        c.setTab(promotions)
        advanceUntilIdle()
        watch.cancel()
        val tab = seen.filter { it.tab == promotions }
        assertFalse("the first look: ${tab.first()}", tab.first().lookedUp)
        assertTrue(tab.any { it.phase == ListPhase.Loading && it.lookedUp })

        source.cached = ThreadPage(mixed.take(1), null)
        seen.clear()
        val again = launch(UnconfinedTestDispatcher(testScheduler)) { c.state.collect { seen += it } }
        c.setTab(transactions)
        advanceUntilIdle()
        again.cancel()
        assertTrue("no wait with a copy", seen.none { it.tab == transactions && it.phase == ListPhase.Loading && it.lookedUp })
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
        c.setTab(primary)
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
        c.setTab(primary)
        advanceUntilIdle()
        assertEquals(listOf("t1", "t4"), c.ids)
    }

    @Test
    fun `an answer for the tab that was left is dropped`() = runTest {
        server(mixed)
        val c = ThreadListController(source, this, MailFilter(), autoLoad = false)
        c.start(primary)
        c.setTab(transactions)
        advanceUntilIdle()
        assertEquals(transactions, c.state.value.tab)
        assertEquals(listOf("t3"), c.ids)
    }

    @Test
    fun `mark all read is for the shown tab`() = runTest {
        server(mixed)
        val c = primary()
        source.markReadCount = 2
        c.markAllRead()
        advanceUntilIdle()
        assertEquals(primary.rules, source.markReads.single().rules)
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

    // ---- the user's own tabs ----

    private val travel = Label(5, "Travel")
    private val trips = InboxTabSpec("trips", "Trips", categories = setOf("shipping"), labels = setOf(5))
    private val withTrips = inboxTabs(DefaultInboxTabs.withTab(trips), listOf(travel))

    private fun List<InboxTab>.tab(id: String) = first { it.id == id }

    /** Four hundred mails: every third one shipping, every fifth one Travel, every seventh one marketing, the rest is work. */
    private fun inbox() = FakeInbox(
        (1L..400L).map { i ->
            val category = if (i % 3 == 0L) {
                "shipping"
            } else if (i % 7 == 0L) {
                "marketing"
            } else {
                "work"
            }
            FakeMail(i, category = category, labels = if (i % 5 == 0L) setOf(5) else emptySet(), unread = i % 2 == 0L)
        },
        listOf(travel),
    ).also { source.answer = it::threads }

    private fun ids(range: LongProgression, keep: (Long) -> Boolean) = range.filter(keep).map { "t$it" }

    @Test
    fun `a tab of categories and labels grows downwards only, in one order`() = runTest {
        inbox()
        val c = ThreadListController(source, this, MailFilter(), autoLoad = false)
        c.start(withTrips.tab("trips"))
        advanceUntilIdle()
        val expected = ids(400L downTo 1L) { it % 3 == 0L || it % 5 == 0L }
        var before = c.ids
        assertEquals(expected.take(before.size), before)
        while (c.state.value.nextCursor != null) {
            c.loadMore()
            advanceUntilIdle()
            assertEquals("nothing gets in between", before, c.ids.take(before.size))
            assertTrue(c.ids.size > before.size)
            before = c.ids
        }
        assertEquals(expected, before)
    }

    @Test
    fun `a refresh of such a tab keeps what was read further down and where it goes on`() = runTest {
        val inbox = inbox()
        val c = ThreadListController(source, this, MailFilter(), autoLoad = false)
        c.start(withTrips.tab("trips"))
        advanceUntilIdle()
        c.loadMore()
        advanceUntilIdle()
        val before = c.state.value
        inbox.mails = inbox.mails.filterNot { it.id == 399L } + FakeMail(401, labels = setOf(5)) // one left, one arrived
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertEquals(listOf("t401") + before.items.map { it.threadId }.minus("t399"), c.ids)
        assertEquals(before.nextCursor, c.state.value.nextCursor)
        assertSame(before.items.last(), c.state.value.items.last())
    }

    @Test
    fun `offline such a tab shows what it had`() = runTest {
        inbox()
        source.remembers = true
        val first = ThreadListController(source, this, MailFilter(), autoLoad = false)
        first.start(withTrips.tab("trips"))
        advanceUntilIdle()
        source.pageFailure = DamailException.Network(java.io.IOException("offline"))
        val later = ThreadListController(source, this, MailFilter(), autoLoad = false)
        later.start(withTrips.tab("trips"))
        advanceUntilIdle()
        assertEquals(ListPhase.Ready, later.state.value.phase)
        assertEquals(first.ids.take(PAGE_SIZE), later.ids)
        // Under other rules that copy is worth nothing.
        later.setTabs(tabs, primary)
        advanceUntilIdle()
        assertEquals(ListPhase.Failed, later.state.value.phase)
    }

    @Test
    fun `the unread filter works in a tab with labels`() = runTest {
        inbox()
        val c = ThreadListController(source, this, MailFilter(), initialUnreadOnly = true, autoLoad = false)
        c.start(withTrips.tab("trips"))
        advanceUntilIdle()
        val expected = ids(400L downTo 1L) { it % 2 == 0L && (it % 3 == 0L || it % 5 == 0L) }
        assertEquals(expected.take(c.ids.size), c.ids)
        assertEquals(setOf("category:shipping is:unread", "label:Travel is:unread"), source.searches.toSet())
    }

    @Test
    fun `a tab whose labels are all gone is empty, not the whole inbox`() = runTest {
        inbox()
        val c = primary()
        source.searches.clear()
        val gone = inboxTabs(listOf(InboxTabSpec("x", "X", labels = setOf(9))), listOf(travel))
        c.setTabs(gone, gone.tab("x"))
        advanceUntilIdle()
        assertTrue(c.ids.isEmpty())
        assertEquals(ListPhase.Ready, c.state.value.phase)
        assertNull(c.state.value.nextCursor)
        assertTrue("${source.searches}", source.searches.isEmpty())
    }

    @Test
    fun `a changed tab stays open under its new rules, starting from the rows that still belong to it`() = runTest {
        inbox()
        val c = primary()
        c.setTabs(withTrips, withTrips.tab("trips"))
        advanceUntilIdle()
        c.setTab(withTrips.tab(TAB_PROMOTIONS))
        advanceUntilIdle()
        c.setTab(withTrips.tab("trips"))
        advanceUntilIdle()

        val less = inboxTabs(DefaultInboxTabs.withTab(trips.copy(categories = emptySet())), listOf(travel))
        c.setTabs(less, less.tab("trips"))
        assertEquals("trips", c.state.value.tab.id)
        assertEquals(ListPhase.Ready, c.state.value.phase)
        assertTrue(c.state.value.items.all { it.labels.isNotEmpty() })
        assertFalse(c.state.value.settled)
        advanceUntilIdle()
        assertEquals(ids(400L downTo 1L) { it % 5 == 0L }.take(PAGE_SIZE), c.ids.take(PAGE_SIZE))
        // The lists of the other tabs were read under the old rules: nothing of them is shown again.
        c.setTab(less.first())
        advanceUntilIdle()
        assertEquals(ids(400L downTo 1L) { it % 3 != 0L && it % 5 != 0L && it % 7 != 0L }.take(12), c.ids.take(12))
    }

    @Test
    fun `mail of a tab that was removed is back in primary`() = runTest {
        inbox()
        val c = ThreadListController(source, this, MailFilter(), autoLoad = false)
        c.start(withTrips.first())
        advanceUntilIdle()
        assertFalse("t400" in c.ids)
        val none = inboxTabs(emptyList(), listOf(travel))
        c.setTabs(none, none.first())
        advanceUntilIdle()
        assertEquals(ids(400L downTo 351L) { true }, c.ids.take(PAGE_SIZE))
    }

    // ---- actions on a list of several searches ----

    /**
     * "talk" is found by its category at the top and by its label on the second page: an older mail of it has the label. The
     * searches of the tab find it twice, so it could come back where it is older.
     */
    private fun talk() = inbox().apply {
        val older = FakeMail(199, "talk", category = "work", labels = setOf(5))
        mails = mails.filterNot { it.id == older.id } + older + FakeMail(500, "talk", category = "shipping")
    }

    private fun FakeInbox.archive(thread: String) {
        mails = mails.filterNot { it.thread == thread }
    }

    private suspend fun TestScope.trips(pages: Int = 1): ThreadListController {
        val c = ThreadListController(source, this, MailFilter(), autoLoad = false, reconcileDelayMillis = 100)
        c.start(withTrips.tab("trips"))
        advanceUntilIdle()
        repeat(pages - 1) {
            c.loadMore()
            advanceUntilIdle()
        }
        return c
    }

    @Test
    fun `a page read before the server has archived a conversation does not bring it back`() = runTest {
        val inbox = talk()
        val c = trips()
        assertEquals("talk", c.ids.first())
        val done = CompletableDeferred<Unit>().also { source.actionDelivery = it }
        c.act(RowAction.Archive, setOf("talk"))
        c.loadMore()
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertTrue(c.ids.size > PAGE_SIZE)
        assertFalse("talk" in c.ids)
        inbox.archive("talk")
        done.complete(Unit)
        advanceUntilIdle()
        assertFalse("talk" in c.ids)
        // Moved back into the inbox elsewhere: from now on the server knows better.
        inbox.mails += FakeMail(501, "talk", category = "shipping")
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertEquals("talk", c.ids.first())
    }

    @Test
    fun `nor does a page that was on its way before the action and comes after it`() = runTest {
        val inbox = talk()
        val c = trips()
        val arrived = CompletableDeferred<Unit>().also { source.pageDelivery = it }
        c.loadMore()
        runCurrent()
        source.pageDelivery = null
        c.act(RowAction.Archive, setOf("talk"))
        inbox.archive("talk")
        advanceUntilIdle()
        arrived.complete(Unit)
        advanceUntilIdle()
        assertTrue(c.ids.size > PAGE_SIZE)
        assertFalse("talk" in c.ids)
    }

    @Test
    fun `an action the server refuses is undone far down as well, whatever came in meanwhile`() = runTest {
        val inbox = inbox()
        val c = trips(pages = 3)
        val before = c.ids
        val target = before[before.size - 3]
        val done = CompletableDeferred<Unit>().also { source.actionDelivery = it }
        source.batchFailure = DamailException.Http(409, "conflict")
        c.act(RowAction.Trash, setOf(target))
        inbox.mails += FakeMail(500, category = "shipping")
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertEquals(listOf("t500") + (before - target), c.ids)
        done.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("t500") + before, c.ids)
    }

    @Test
    fun `it is undone in the tab that was opened meanwhile`() = runTest {
        inbox()
        val c = trips()
        c.setTab(InboxTab.All)
        advanceUntilIdle()
        repeat(3) {
            c.loadMore()
            advanceUntilIdle()
        }
        val all = c.ids
        c.setTab(withTrips.tab("trips"))
        advanceUntilIdle()
        val target = c.ids[40]
        assertTrue("not on the first page of the whole inbox", all.indexOf(target) >= PAGE_SIZE)
        val done = CompletableDeferred<Unit>().also { source.actionDelivery = it }
        source.batchFailure = DamailException.Http(409, "conflict")
        c.act(RowAction.Trash, setOf(target))
        c.setTab(InboxTab.All)
        advanceUntilIdle()
        assertEquals(all - target, c.ids)
        done.complete(Unit)
        advanceUntilIdle()
        assertEquals(all, c.ids)
    }

    @Test
    fun `a flag the server refuses is taken back far down as well`() = runTest {
        val inbox = inbox()
        val c = trips(pages = 3)
        val target = c.ids[c.ids.size - 3]
        val done = CompletableDeferred<Unit>().also { source.actionDelivery = it }
        source.batchFailure = DamailException.Http(409, "conflict")
        c.act(RowAction.Star, setOf(target))
        inbox.mails += FakeMail(500, category = "shipping")
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertTrue(c.state.value.items.single { it.threadId == target }.flagged)
        done.complete(Unit)
        advanceUntilIdle()
        assertTrue(c.state.value.items.none { it.flagged })
    }

    /** The question before a deletion: while it is open the mail may get another category. */
    @Test
    fun `mail that went to another tab during the question is deleted there too`() = runTest {
        val inbox = inbox()
        val c = trips()
        val changes = RowChanges(c) { MailNav() }
        c.setTab(withTrips.first())
        advanceUntilIdle()
        c.setTab(withTrips.tab("trips"))
        advanceUntilIdle()
        changes.act(RowAction.Trash, setOf("t399"))
        inbox.mails = inbox.mails.map { if (it.id == 399L) it.copy(category = "work") else it }
        c.refresh(userInitiated = false)
        advanceUntilIdle()
        assertFalse("t399" in c.ids)
        changes.confirm()
        inbox.archive("t399")
        advanceUntilIdle()
        assertEquals(listOf(listOf("t399") to ThreadAction.Trash), source.batches)
        c.setTab(withTrips.first())
        assertFalse("t399" in c.ids)
        advanceUntilIdle()
        assertFalse("t399" in c.ids)
    }
}

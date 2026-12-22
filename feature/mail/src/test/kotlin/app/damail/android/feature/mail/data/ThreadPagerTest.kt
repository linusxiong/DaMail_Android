package app.damail.android.feature.mail.data

import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.model.Label
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.FakeInbox
import app.damail.android.feature.mail.FakeMail
import app.damail.android.feature.mail.list.InboxTab
import app.damail.android.feature.mail.list.RowPosition
import app.damail.android.feature.mail.list.TAB_ALL
import app.damail.android.feature.mail.list.TAB_PRIMARY
import app.damail.android.feature.mail.list.inboxTabs
import app.damail.android.feature.mail.list.position
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The lists of an inbox split into tabs, read from a server that answers as the real one does ([FakeInbox]). */
class ThreadPagerTest {
    private val labels = listOf(Label(5, "Travel"), Label(6, "City trips"), Label(7, "Later"))
    private val money = InboxTabSpec("money", "Money", categories = setOf("finance", "shipping"))
    private val trips = InboxTabSpec("trips", "Trips", categories = setOf("social"), labels = setOf(5, 6))
    private val later = InboxTabSpec("later", "Later", labels = setOf(7))
    private val tabs = inboxTabs(listOf(money, trips, later), labels)

    private fun tab(id: String) = tabs.first { it.id == id }

    private fun FakeInbox.pager() = ThreadPager { query, search, cursor, limit ->
        assertEquals("inbox", query.view)
        threads(search, cursor, limit)
    }

    /** Every page of a tab. A new pager for each: nothing but the cursor may carry over. */
    private fun FakeInbox.pages(tab: InboxTab, unreadOnly: Boolean = false): List<SortedPage> = runBlocking {
        val pages = ArrayList<SortedPage>()
        var cursor: String? = null
        do {
            pages += pager().page(MailFilter().toQuery(unreadOnly, tab), cursor)
            cursor = pages.last().nextCursor
            check(pages.size < 200) { "no end" }
        } while (cursor != null)
        pages
    }

    private fun FakeInbox.list(id: String, unreadOnly: Boolean = false) =
        pages(tab(id), unreadOnly).flatMap { page -> page.rows.map { it.threadId } }.distinct()

    private fun random(seed: Int, count: Int, threads: Int) = Random(seed).let { r ->
        FakeInbox(
            (1L..count).map { id ->
                FakeMail(
                    id = id,
                    thread = "t${if (threads == 0) id else r.nextLong(threads.toLong())}",
                    category = listOf(null, "work", "work", "finance", "shipping", "social", "marketing").random(r),
                    labels = listOf(5L, 6L, 7L, 8L).filterTo(HashSet()) { r.nextInt(8) == 0 },
                    inInbox = threads == 0 || r.nextInt(4) > 0,
                    unread = r.nextInt(4) == 0,
                )
            },
            labels + Label(8, "Unclaimed"),
        )
    }

    @Test
    fun `several searches come as one list, newest first, page after page`() {
        val inbox = random(seed = 1, count = 1500, threads = 0)
        val pages = inbox.pages(tab("trips"))
        assertTrue("${pages.size} pages", pages.size > 3)
        val rows = pages.flatMap { it.items }
        assertEquals(rows.sortedByDescending { it.position }.map { it.threadId }, rows.map { it.threadId })
        assertEquals(rows.size, rows.distinctBy { it.threadId }.size)
        val expected =
            inbox.mails.sortedByDescending { it.id }.filter {
                5L in it.labels || 6L in it.labels ||
                    (it.category == "social" && 7L !in it.labels)
            }
        assertEquals(expected.map { it.thread }, pages.flatMap { it.rows }.map { it.threadId })
    }

    @Test
    fun `a page ends where a search has not been read further, not where the others ended`() = runBlocking {
        // A hundred new social mails, and one label far down with sixty.
        val inbox = FakeInbox(
            (1L..60L).map { FakeMail(it, labels = setOf(5)) } + (101L..200L).map { FakeMail(it, category = "social") },
            labels,
        )
        val first = inbox.pager().page(MailFilter().toQuery(tab = tab("trips")), null)
        assertEquals((200L downTo 151L).map { "t$it" }, first.items.map { it.threadId })
        assertEquals(151L, first.end?.id)
        assertEquals((200L downTo 101L).map { "t$it" } + (60L downTo 1L).map { "t$it" }, inbox.list("trips"))
    }

    @Test
    fun `a mail that arrives between two pages neither hides nor repeats one`() = runBlocking {
        val inbox = random(seed = 2, count = 600, threads = 0)
        val query = MailFilter().toQuery(tab = tab("trips"))
        val expected = inbox.list("trips")
        val rows = ArrayList<String>()
        var cursor: String? = null
        var id = 601L
        do {
            val page = inbox.pager().page(query, cursor)
            rows += page.rows.map { it.threadId }
            cursor = page.nextCursor
            repeat(30) { inbox.mails += FakeMail(id++, category = "social", labels = setOf(5)) }
        } while (cursor != null)
        assertEquals(expected, rows)
    }

    @Test
    fun `a single mail is in one tab, and in the one its row says`() {
        val inbox = random(seed = 3, count = 900, threads = 0)
        val lists = tabs.filter { it.id != TAB_ALL }.associate { it.id to inbox.list(it.id) }
        assertEquals(inbox.mails.map { it.thread }.sorted(), lists.values.flatten().sorted())
        assertEquals(
            inbox.mails.filter {
                7L in it.labels && 5L !in it.labels && 6L !in it.labels
            }.map { it.thread }.toSet(),
            lists.getValue("later").toSet(),
        )
    }

    /** Conversations with mail in other folders, labels on some of it, other categories: at worst one is in two tabs. */
    @Test
    fun `no conversation is missing from all tabs`() {
        (1..60).forEach { seed ->
            val inbox = random(seed, count = 60 + seed * 4, threads = 40 + seed)
            listOf(false, true).forEach { unreadOnly ->
                val shown = tabs.filter { it.id != TAB_ALL }.flatMap { inbox.list(it.id, unreadOnly) }.toSet()
                val all = inbox.rows(if (unreadOnly) "is:unread" else null).map { it.threadId }.toSet()
                assertEquals("seed $seed, unread only: $unreadOnly", all, shown)
            }
        }
    }

    @Test
    fun `a label on mail outside the inbox leaves the conversation in primary`() {
        val inbox = FakeInbox(
            listOf(
                FakeMail(1, "answered", category = "work", labels = setOf(5), inInbox = false),
                FakeMail(2, "answered", category = "work"),
                FakeMail(3, "older", category = "work", labels = setOf(5)),
                FakeMail(4, "older", category = "work"),
                // The first tab of its labels is "Trips", which cannot find it; "Later" leaves it to that one.
                FakeMail(5, "both", labels = setOf(5), inInbox = false),
                FakeMail(6, "both", labels = setOf(7)),
            ),
            labels,
        )
        assertEquals(listOf("both", "answered"), inbox.list(TAB_PRIMARY))
        assertEquals(listOf("older"), inbox.list("trips"))
        assertEquals(emptyList<String>(), inbox.list("later"))
    }

    @Test
    fun `primary looks into the labels on its page only, once, and goes on where it was`() = runBlocking {
        val inbox = FakeInbox(
            (1L..400L).map {
                FakeMail(
                    it,
                    category = "work",
                    labels = if (it % 2 ==
                        0L
                    ) {
                        setOf(5)
                    } else {
                        emptySet()
                    },
                )
            },
            labels,
        )
        val pages = inbox.pages(tab(TAB_PRIMARY))
        assertEquals((399L downTo 1L step 2).map { "t$it" }, pages.flatMap { it.rows }.map { it.threadId })
        assertEquals(8, inbox.asked.count { it.first == null })
        assertTrue(inbox.asked.none { it.first == "label:Later" })
        // Two pages of a hundred rows hold the label; every page of the inbox reads the one it is on.
        assertTrue("${inbox.asked}", inbox.asked.count { it.first == "label:Travel" } <= 8)
    }

    @Test
    fun `without labels a page is one request with the server's own cursor`() = runBlocking {
        val inbox = random(seed = 4, count = 200, threads = 0)
        val plain = inboxTabs(listOf(money), labels)
        listOf(plain.first(), plain[1], InboxTab.All).forEach { tab ->
            inbox.asked.clear()
            val query = MailFilter().toQuery(tab = tab).copy(view = "inbox")
            val next = inbox.pager().page(query, null).nextCursor
            assertEquals(next, next?.toLong().toString())
            inbox.pager().page(query, next)
            assertEquals(listOf(null, next), inbox.asked.map { it.second })
        }
    }

    @Test
    fun `a cursor that is none of ours starts from the top`() = runBlocking {
        val inbox = random(seed = 5, count = 200, threads = 0)
        val query = MailFilter().toQuery(tab = tab("trips"))
        val top = inbox.pager().page(query, null)
        assertEquals(top.items, inbox.pager().page(query, "MjAyNi0x").items)
        assertNull(SortedPage().end as RowPosition?)
    }

    // ---- unread mail ----

    @Test
    fun `mark all read takes what the tab shows as unread, also where another mail than the labelled one is`() = runBlocking {
        val inbox = FakeInbox(
            listOf(
                FakeMail(1, "talk", category = "work", labels = setOf(5)),
                FakeMail(2, "talk", category = "work", unread = true), // the answer came later and has no label
                FakeMail(3, "party", category = "social", unread = true),
                FakeMail(4, "bill", category = "finance", unread = true),
                FakeMail(5, "sent", category = "work", labels = setOf(5), inInbox = false),
                FakeMail(6, "sent", category = "work", unread = true),
                FakeMail(7, "read", category = "social"),
                FakeMail(8, "later", category = "social", labels = setOf(7), unread = true),
            ),
            labels,
        )
        suspend fun unread(id: String) = inbox.pager().unread(MailFilter().toQuery(tab = tab(id)))
        assertEquals(setOf("talk", "party"), unread("trips"))
        assertEquals(setOf("bill"), unread("money"))
        assertEquals(setOf("later"), unread("later"))
        assertEquals(setOf("sent"), unread(TAB_PRIMARY))
        assertEquals(setOf("trips", "money", "later", TAB_PRIMARY), inbox.tabsWithUnread())
    }

    @Test
    fun `mark all read in primary leaves a conversation alone that its newest mail puts into another tab`() = runBlocking {
        val inbox = FakeInbox(
            listOf(
                FakeMail(1, "order", category = "work", unread = true),
                FakeMail(2, "order", category = "shipping"),
                FakeMail(3, "question", category = "finance", unread = true),
                FakeMail(4, "question", category = "work"),
                FakeMail(5, "note", category = "work", unread = true),
            ),
            labels,
        )
        assertEquals(setOf("note", "question"), inbox.list(TAB_PRIMARY).toSet())
        assertEquals(setOf("note", "question"), inbox.pager().unread(MailFilter().toQuery(tab = tab(TAB_PRIMARY))))
    }

    @Test
    fun `mark all read never takes more than the tab shows as unread`() {
        (1..40).forEach { seed ->
            val inbox = random(seed, count = 200, threads = 90)
            tabs.filter { it.id != TAB_ALL }.forEach { tab ->
                val shown = inbox.pages(tab).flatMap { it.rows }.filter { it.unread }.map { it.threadId }.toSet()
                val marked = runBlocking { inbox.pager().unread(MailFilter().toQuery(tab = tab)) }
                assertTrue("seed $seed, ${tab.id}: ${marked - shown}", shown.containsAll(marked))
                // Unread mail in another folder stays as it is, though its conversation is shown as unread.
                val unread = inbox.rows("is:unread").map { it.threadId }.toSet()
                if (tab.id == TAB_PRIMARY) assertEquals("seed $seed", shown intersect unread, marked)
            }
        }
    }

    private suspend fun FakeInbox.tabsWithUnread(): Set<String> {
        val custom = tabs.filter { it.id != TAB_ALL && it.id != TAB_PRIMARY }
        return pager().tabsWithUnread(
            MailFilter().toQuery(tab = tab(TAB_PRIMARY)),
            custom.associate {
                it.id to
                    MailFilter().toQuery(tab = it)
            },
            TAB_PRIMARY,
        )
    }

    @Test
    fun `a tab whose unread mail is far down is asked by itself`() = runBlocking {
        val inbox = FakeInbox(
            listOf(FakeMail(1, category = "finance", unread = true)) + (2L..300L).map { FakeMail(it, category = "work", unread = true) },
            labels,
        )
        assertEquals(setOf(TAB_PRIMARY, "money"), inbox.tabsWithUnread())
        assertTrue("category:finance category:shipping is:unread" to null in inbox.asked)
    }
}

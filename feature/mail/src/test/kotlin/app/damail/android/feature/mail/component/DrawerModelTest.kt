package app.damail.android.feature.mail.component

import android.content.Context
import android.content.res.Resources
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.model.AccountStat
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.CountPair
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.SearchLang
import app.damail.android.feature.mail.search.categoryQuery
import app.damail.android.feature.mail.search.labelQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the drawer lists, with which counters, and which row is the current one. Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DrawerModelTest {
    private val resources: Resources = ApplicationProvider.getApplicationContext<Context>().resources

    private val alice = AccountSummary(1, "Alice", "alice@example.com", inboxUnread = 5)
    private val bob = AccountSummary(2, "Bob", "bob@example.com", inboxUnread = 0, status = AccountStatus.Error)
    private val aliceInbox = Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox", unreadCount = 5, localCount = 40)
    private val aliceSent = Folder(11, 1, "Sent", "Sent", specialUse = "\\Sent", unreadCount = 0, localCount = 7)
    private val aliceJunk = Folder(12, 1, "Junk", "Junk", specialUse = "\\Junk", unreadCount = 3, localCount = 3)
    private val aliceProjects = Folder(13, 1, "Projects", "Projects", unreadCount = 2, localCount = 9)
    private val bobInbox = Folder(20, 2, "INBOX", "INBOX", specialUse = "\\Inbox")
    private val invoices =
        Label(1, "Invoices", names = mapOf("zh-CN" to "发票", "en" to "Invoices"), color = "blue", pinned = true, total = 4, unread = 1)
    private val hidden = Label(2, "Hidden", pinned = false, total = 9, unread = 9)
    private val noColor = Label(3, "Travel and bookings", color = "", pinned = true)
    private val work = MailCategory("work", "Work", color = "blue")
    private val important = MailCategory("important", "Important", color = "red")
    private val spam = MailCategory("spam", "Spam")
    private val finance = MailCategory("finance", "", color = "#ff8800")

    private val stats =
        MailStats(
            accounts = listOf(AccountStat(1, inboxUnread = 5)),
            inboxUnreadTotal = 5,
            importantUnread = 2,
            unreadTotal = 6,
            starredTotal = 3,
            sentTotal = 7,
            junkTotal = 3,
            riskyTotal = 4,
            riskyUnread = 1,
            allTotal = 80,
            waitingTotal = 2,
            categories = mapOf("work" to CountPair(total = 8, unread = 3), "finance" to CountPair(total = 5, unread = 0)),
            labels = mapOf("1" to CountPair(total = 12, unread = 6)),
        )

    private val nav =
        MailNav(
            accounts = listOf(alice, bob),
            folders = listOf(aliceInbox, aliceSent, aliceJunk, aliceProjects, bobInbox),
            labels = listOf(invoices, hidden, noColor),
            categories = listOf(work, important, spam, finance),
            stats = stats,
            ready = true,
        )

    private fun MailNav.with(accounts: List<AccountSummary> = this.accounts, stats: MailStats? = this.stats) =
        MailNav(accounts, folders, labels, categories, stats, ready)

    private fun entries(
        current: MailFilter = MailFilter(),
        nav: MailNav = this.nav,
        lang: SearchLang = SearchLang.En,
        expanded: Set<Long> = emptySet(),
    ) = drawerEntries(nav, current, lang, resources, expanded)

    private fun List<DrawerEntry>.items() = filterIsInstance<DrawerEntry.Item>()

    private fun List<DrawerEntry>.item(key: String) = items().first { it.key == key }

    @Test fun `the drawer starts with the header, then every view the picker had`() {
        val list = entries()
        assertEquals(DrawerEntry.Header, list.first())
        val views = list.items().takeWhile { it.key.startsWith("view:") }
        assertEquals(
            listOf("Inbox", "Starred", "Important", "Needs reply", "Awaiting reply", "Unread", "Sent", "All Mail", "Junk", "Risky"),
            views.map { it.title },
        )
        assertEquals(
            listOf(MailView.Inbox, MailView.Starred, MailView.Important, MailView.Inbox, MailView.Waiting, MailView.Unread),
            views.take(6).map { it.filter.view },
        )
        assertEquals(NeedsReplyFilter, views[3].filter)
    }

    @Test fun `all mail and junk only appear when the mailboxes have such folders`() {
        val plain = MailNav(accounts = listOf(alice), folders = listOf(aliceInbox, aliceSent), stats = stats, ready = true)
        val titles = entries(nav = plain).items().takeWhile { it.key.startsWith("view:") }.map { it.title }
        assertFalse("All Mail" in titles)
        assertFalse("Junk" in titles)
        assertTrue("Risky" in titles && "Sent" in titles)
    }

    @Test fun `every row has its own key and the sections come in the order categories labels mailboxes`() {
        val list = entries(expanded = setOf(1L))
        assertEquals(list.size, list.map { it.key }.toSet().size)
        val sections = list.filterIsInstance<DrawerEntry.Section>().map { it.titleRes }
        assertEquals(listOf(R.string.mail_section_categories, R.string.mail_section_labels, R.string.mail_section_accounts), sections)
        assertEquals(listOf("header", "item", "section"), list.map { it.type }.distinct())
    }

    @Test fun `view counters follow the old picker rules`() {
        val list = entries()
        assertEquals(NavCount(5, CountLevel.Unread), list.item("view:inbox").count)
        assertEquals(NavCount(2, CountLevel.Unread), list.item("view:important").count)
        assertEquals(NavCount(6, CountLevel.Total), list.item("view:unread").count)
        assertEquals(NavCount(3, CountLevel.Total), list.item("view:starred").count)
        assertEquals(NavCount(7, CountLevel.Total), list.item("view:sent").count)
        assertEquals(NavCount(80, CountLevel.Total), list.item("view:all").count)
        assertEquals(NavCount(4, CountLevel.Warning), list.item("view:risky").count)
        assertEquals(NavCount(2, CountLevel.Total), list.item("view:waiting").count)
        assertNull(list.item("view:needs-reply").count)
    }

    @Test fun `waiting is bold once a reminder is due and risky is calm without unread`() {
        val due = nav.with(stats = stats.copy(followUpsDue = 1, riskyUnread = 0))
        val list = entries(nav = due)
        assertEquals(NavCount(1, CountLevel.Unread), list.item("view:waiting").count)
        assertEquals(NavCount(4, CountLevel.Total), list.item("view:risky").count)
    }

    @Test fun `no counters before the statistics arrive`() {
        val list = entries(nav = nav.with(stats = null))
        assertTrue(list.items().filter { it.key.startsWith("view:") }.all { it.count == null })
    }

    @Test fun `categories skip important and spam and count unread before total`() {
        val categories = entries().items().filter { it.key.startsWith("category:") }
        assertEquals(listOf("category:work", "category:finance"), categories.map { it.key })
        assertEquals(MailFilter(view = MailView.All, query = categoryQuery("work")), categories[0].filter)
        assertEquals(NavCount(3, CountLevel.Unread), categories[0].count)
        assertEquals(NavCount(5, CountLevel.Total), categories[1].count)
        assertEquals("finance", categories[1].title)
        assertEquals(DrawerLeading.Dot(Color(0xFFFF8800)), categories[1].leading)
    }

    @Test fun `only pinned labels are listed, named in the interface language`() {
        val en = entries().items().filter { it.key.startsWith("label:") }
        assertEquals(listOf("Invoices", "Travel and bookings"), en.map { it.title })
        val zh = entries(lang = SearchLang.Zh).items().filter { it.key.startsWith("label:") }
        assertEquals("发票", zh[0].title)
        assertEquals(MailFilter(view = MailView.All, query = labelQuery("发票")), zh[0].filter)
        // A name with spaces is quoted in the search syntax.
        assertEquals(MailFilter(view = MailView.All, query = "label:\"Travel and bookings\""), en[1].filter)
    }

    @Test fun `a label counter prefers the statistics and a missing color falls back to the theme`() {
        val labels = entries().items().filter { it.key.startsWith("label:") }
        assertEquals(NavCount(6, CountLevel.Unread), labels[0].count)
        assertNull(labels[1].count)
        assertEquals(DrawerLeading.Dot(Color(0xFF1677FF)), labels[0].leading)
        assertEquals(DrawerLeading.Dot(null), labels[1].leading)
    }

    @Test fun `each mailbox is a row, its folders only when expanded and never its inbox`() {
        val collapsed = entries().items().filter { it.key.startsWith("account:") || it.key.startsWith("folder:") }
        assertEquals(listOf("account:1", "account:2"), collapsed.map { it.key })
        assertEquals(1L, collapsed[0].expandAccountId)
        assertNull("Bob has only an inbox, nothing to expand", collapsed[1].expandAccountId)

        val open = entries(expanded = setOf(1L)).items().filter { it.key.startsWith("account:") || it.key.startsWith("folder:") }
        assertEquals(listOf("account:1", "folder:11", "folder:12", "folder:13", "account:2"), open.map { it.key })
        assertTrue(open[0].expanded)
        assertTrue(open.filter { it.key.startsWith("folder:") }.all { it.indented })
    }

    @Test fun `mailbox rows scope the list the way the account card did`() {
        val list = entries(expanded = setOf(1L))
        assertEquals(MailFilter(view = null, accountId = 1), list.item("account:1").filter)
        assertEquals(MailFilter(view = null, folderId = 13), list.item("folder:13").filter)
        assertEquals("Alice", list.item("account:1").title)
        assertEquals(NavCount(5, CountLevel.Unread), list.item("account:1").count)
        assertNull(list.item("account:2").count)
    }

    @Test fun `folders that never hold unread mail show their total, others the unread count`() {
        val list = entries(expanded = setOf(1L))
        assertEquals(NavCount(7, CountLevel.Total), list.item("folder:11").count)
        assertEquals(NavCount(3, CountLevel.Total), list.item("folder:12").count)
        assertEquals(NavCount(2, CountLevel.Unread), list.item("folder:13").count)
        assertEquals("Sent", list.item("folder:11").title)
        assertEquals("Projects", list.item("folder:13").title)
    }

    @Test fun `a failed mailbox gets the attention dot and a nameless one shows its address`() {
        val list = entries(nav = nav.with(accounts = listOf(alice, bob.copy(name = ""))))
        assertTrue((list.item("account:2").leading as DrawerLeading.Dot).attention)
        assertFalse((list.item("account:1").leading as DrawerLeading.Dot).attention)
        assertEquals("bob@example.com", list.item("account:2").title)
    }

    @Test fun `exactly one row is selected and it is the one the list shows`() {
        fun selected(current: MailFilter, expanded: Set<Long> = setOf(1L)) =
            entries(current, expanded = expanded).items().filter { it.selected }.map { it.key }

        assertEquals(listOf("view:inbox"), selected(MailFilter()))
        assertEquals(listOf("view:starred"), selected(MailFilter(view = MailView.Starred)))
        assertEquals(listOf("view:needs-reply"), selected(NeedsReplyFilter))
        assertEquals(listOf("category:work"), selected(MailFilter(view = MailView.All, query = categoryQuery("work"))))
        assertEquals(listOf("label:1"), selected(MailFilter(view = MailView.All, query = labelQuery("Invoices"))))
        assertEquals(listOf("account:2"), selected(MailFilter(view = null, accountId = 2)))
        assertEquals(listOf("folder:12"), selected(MailFilter(view = null, folderId = 12)))
        assertTrue("a list the drawer does not offer selects nothing", selected(MailFilter(query = "from:someone")).isEmpty())
    }

    @Test fun `a label stays selected when the list was opened under its name in the other language`() {
        val inZh = MailFilter(view = MailView.All, query = labelQuery("发票"))
        assertEquals(listOf("label:1"), entries(inZh, lang = SearchLang.En).items().filter { it.selected }.map { it.key })
        val inEn = MailFilter(view = MailView.All, query = labelQuery("invoices"))
        assertEquals(listOf("label:1"), entries(inEn, lang = SearchLang.Zh).items().filter { it.selected }.map { it.key })
        val narrowed = MailFilter(view = MailView.All, query = labelQuery("Invoices") + " from:someone")
        assertTrue(entries(narrowed).items().none { it.selected })
    }

    @Test fun `a pushed page with its own title still highlights its row`() {
        val titled = MailFilter(view = null, accountId = 1, title = "Alice's mail")
        assertEquals(listOf("account:1"), entries(titled).items().filter { it.selected }.map { it.key })
    }

    @Test fun `the mailbox of the current list is the one that starts expanded`() {
        assertEquals(1L, scopedAccountId(MailFilter(view = null, accountId = 1), nav))
        assertEquals(1L, scopedAccountId(MailFilter(view = null, folderId = 12), nav))
        assertNull(scopedAccountId(MailFilter(), nav))
    }

    @Test fun `counts shorten for a narrow column`() {
        assertEquals("999", shortCount(999, SearchLang.En))
        assertEquals("12.3k", shortCount(12_345, SearchLang.En))
        assertEquals("1.2万", shortCount(12_345, SearchLang.Zh))
    }
}

package app.damail.android.feature.mail.mailboxes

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
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.mail.component.CountLevel
import app.damail.android.feature.mail.component.NavCount
import app.damail.android.feature.mail.component.NeedsReplyFilter
import app.damail.android.feature.mail.component.shortCount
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

/** What the mailboxes page lists, with which counters, and what each row opens. Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MailboxesModelTest {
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
    private val hiddenLabel = Label(2, "Hidden", pinned = false, total = 9, unread = 9)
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
            draftsTotal = 2,
            categories = mapOf("work" to CountPair(total = 8, unread = 3), "finance" to CountPair(total = 5, unread = 0)),
            labels = mapOf("1" to CountPair(total = 12, unread = 6)),
        )

    private val nav =
        MailNav(
            accounts = listOf(alice, bob),
            folders = listOf(aliceInbox, aliceSent, aliceJunk, aliceProjects, bobInbox),
            labels = listOf(invoices, hiddenLabel, noColor),
            categories = listOf(work, important, spam, finance),
            stats = stats,
            ready = true,
        )

    private fun MailNav.with(accounts: List<AccountSummary> = this.accounts, stats: MailStats? = this.stats) =
        MailNav(accounts, folders, labels, categories, stats, ready)

    private fun open(vararg sections: String) = sections.associateWith { true }

    private val allOpen = open(accountSection(1), accountSection(2), LABELS_SECTION, CATEGORIES_SECTION)

    private fun entries(
        nav: MailNav = this.nav,
        hidden: Set<String> = emptySet(),
        editing: Boolean = false,
        expanded: Map<String, Boolean> = emptyMap(),
        lang: SearchLang = SearchLang.En,
    ) = mailboxEntries(nav, hidden, editing, expanded, lang, resources)

    private fun List<MailboxEntry>.rows() = filterIsInstance<MailboxEntry.Row>()

    private fun List<MailboxEntry>.sections() = filterIsInstance<MailboxEntry.Section>()

    private fun List<MailboxEntry>.row(key: String) = rows().first { it.key == key }

    private fun List<MailboxEntry>.smart() = rows().filter { it.check != MailboxCheck.None }

    private val MailboxEntry.Row.filter get() = (route as Route.Mailbox).filter

    // ---- the smart mailboxes ----

    @Test fun `several mailboxes share one inbox row, followed by the inbox of each`() {
        val smart = entries().smart()
        assertEquals(
            listOf(
                "All Inboxes", "Alice", "Bob", "Flagged", "Important", "Needs reply", "Awaiting reply", "Unread", "Sent",
                "Drafts & Outbox", "All Mail", "Junk", "Risky",
            ),
            smart.map { it.title },
        )
        assertEquals(MailFilter(), smart[0].filter)
        assertEquals(MailFilter(view = null, accountId = 1), smart[1].filter)
        assertEquals(MailFilter(view = null, accountId = 2), smart[2].filter)
        assertEquals(MailFilter(view = MailView.Starred), smart[3].filter)
        assertEquals(NeedsReplyFilter, smart[5].filter)
        assertEquals(Route.Outbox, smart[9].route)
        assertEquals(listOf(MailboxIcon.AllInboxes, MailboxIcon.Inbox, MailboxIcon.Inbox), smart.take(3).map { it.icon })
    }

    @Test fun `a single mailbox has one inbox row`() {
        val smart = entries(nav = nav.with(accounts = listOf(alice))).smart()
        assertEquals(listOf("Inbox", "Flagged"), smart.take(2).map { it.title })
        assertEquals(MailboxIcon.Inbox, smart[0].icon)
    }

    @Test fun `all mail and junk only appear when the mailboxes have such folders`() {
        val plain = MailNav(accounts = listOf(alice), folders = listOf(aliceInbox, aliceSent), stats = stats, ready = true)
        val titles = entries(nav = plain).smart().map { it.title }
        assertFalse("All Mail" in titles)
        assertFalse("Junk" in titles)
        assertTrue("Risky" in titles && "Sent" in titles)
    }

    @Test fun `smart counters show unread mail where it matters and totals elsewhere`() {
        val list = entries()
        assertEquals(NavCount(5, CountLevel.Unread), list.row("view:inbox").count)
        assertEquals(NavCount(5, CountLevel.Unread), list.row("inbox:1").count)
        assertNull(list.row("inbox:2").count)
        assertEquals(NavCount(2, CountLevel.Unread), list.row("view:important").count)
        assertEquals(NavCount(6, CountLevel.Total), list.row("view:unread").count)
        assertEquals(NavCount(3, CountLevel.Total), list.row("view:starred").count)
        assertEquals(NavCount(7, CountLevel.Total), list.row("view:sent").count)
        assertEquals(NavCount(2, CountLevel.Total), list.row("outbox").count)
        assertEquals(NavCount(80, CountLevel.Total), list.row("view:all").count)
        assertEquals(NavCount(4, CountLevel.Warning), list.row("view:risky").count)
        assertEquals(NavCount(2, CountLevel.Total), list.row("view:waiting").count)
        assertNull(list.row("view:needs-reply").count)
    }

    @Test fun `waiting stands out once a reminder is due and risky is calm without unread`() {
        val list = entries(nav = nav.with(stats = stats.copy(followUpsDue = 1, riskyUnread = 0)))
        assertEquals(NavCount(1, CountLevel.Unread), list.row("view:waiting").count)
        assertEquals(NavCount(4, CountLevel.Total), list.row("view:risky").count)
    }

    @Test fun `no counters before the statistics arrive`() {
        val views = entries(nav = nav.with(stats = null)).smart().filter { it.key.startsWith("view:") || it.key == "outbox" }
        assertTrue(views.all { it.count == null })
    }

    // ---- editing ----

    @Test fun `hidden mailboxes disappear and come back unticked while editing`() {
        val hidden = setOf("view:important", "inbox:2", "outbox")
        val normal = entries(hidden = hidden).smart().map { it.key }
        assertTrue(hidden.none { it in normal })
        assertEquals(10, normal.size)

        val editing = entries(hidden = hidden, editing = true).smart()
        assertEquals(entries().smart().map { it.key }, editing.map { it.key })
        assertEquals(hidden, editing.filter { it.check == MailboxCheck.Hidden }.map { it.key }.toSet())
    }

    @Test fun `the rows around the end of the card know how many hidden ones follow`() {
        val tail = entries(hidden = setOf("view:important", "view:junk", "view:risky"), editing = true).smart()
        assertEquals(
            mapOf("view:all" to 2, "view:junk" to 1, "view:risky" to 0),
            tail.filter { it.hiddenBelow != null }.associate {
                it.key to
                    it.hiddenBelow
            },
        )
        assertTrue(
            "nothing hidden at the end",
            entries(hidden = setOf("view:important"), editing = true).smart().all {
                it.hiddenBelow ==
                    null
            },
        )
    }

    @Test fun `the inbox cannot be hidden`() {
        val list = entries(hidden = setOf("view:inbox"))
        assertEquals(MailboxCheck.Fixed, list.row("view:inbox").check)
        assertEquals(MailboxCheck.Fixed, entries(hidden = setOf("view:inbox"), editing = true).row("view:inbox").check)
    }

    @Test fun `only smart mailboxes can be chosen`() {
        val list = entries(expanded = allOpen, editing = true).rows()
        val smart = list.takeWhile { !it.last } + list.first { it.last }
        assertTrue(smart.all { it.check != MailboxCheck.None })
        assertTrue(list.drop(smart.size).all { it.check == MailboxCheck.None })
    }

    // ---- sections ----

    @Test fun `a section per mailbox, then labels, then categories`() {
        val list = entries(expanded = allOpen)
        assertEquals(listOf("Alice", "Bob", "Labels", "Categories"), list.sections().map { it.title })
        assertEquals("keys are unique", list.size, list.map { it.key }.toSet().size)
        assertEquals(setOf("row", "section"), list.map { it.type }.toSet())
    }

    @Test fun `sections start folded, but the folders of a single mailbox are open`() {
        assertTrue(entries().sections().none { it.expanded })
        val single = entries(nav = nav.with(accounts = listOf(alice)))
        assertEquals(listOf(accountSection(1)), single.sections().filter { it.expanded }.map { it.key })
        val folded = entries(nav = nav.with(accounts = listOf(alice)), expanded = mapOf(accountSection(1) to false))
        assertTrue("the user's choice wins", folded.sections().none { it.expanded })
    }

    @Test fun `every card is rounded at its own first and last row`() {
        val list = entries(expanded = allOpen)
        var previous: MailboxEntry? = null
        for ((i, entry) in list.withIndex()) {
            if (entry is MailboxEntry.Row) {
                assertEquals(entry.key, previous !is MailboxEntry.Row, entry.first)
                assertEquals(entry.key, list.getOrNull(i + 1) !is MailboxEntry.Row, entry.last)
            }
            previous = entry
        }
    }

    @Test fun `labels and categories without entries have no section`() {
        val list = entries(nav = MailNav(accounts = listOf(alice), folders = listOf(aliceInbox), stats = stats, ready = true))
        assertEquals(listOf("Alice"), list.sections().map { it.title })
    }

    @Test fun `a failed mailbox is marked and a nameless one shows its address`() {
        val sections = entries(nav = nav.with(accounts = listOf(alice, bob.copy(name = "")))).sections()
        assertEquals(listOf(false, true), sections.take(2).map { it.failed })
        assertEquals("bob@example.com", sections[1].title)
    }

    // ---- folders ----

    @Test fun `a mailbox lists its inbox and then its folders in Mail's order`() {
        val drafts = Folder(14, 1, "Drafts", "Drafts", specialUse = "\\Drafts", localCount = 1)
        val trash = Folder(15, 1, "Trash", "Trash", specialUse = "\\Trash")
        val archive = Folder(16, 1, "Archive", "Archive", specialUse = "\\Archive")
        val off = Folder(17, 1, "Off", "Off", syncEnabled = false)
        val rows =
            entries(
                nav = MailNav(listOf(alice), nav.folders + listOf(archive, trash, drafts, off), stats = stats, ready = true),
            ).rows().filter { it.check == MailboxCheck.None }
        assertEquals(listOf("Inbox", "Drafts", "Sent", "Junk", "Trash", "Archive", "Projects"), rows.map { it.title })
        assertEquals(
            listOf(
                MailboxIcon.Inbox,
                MailboxIcon.Drafts,
                MailboxIcon.Sent,
                MailboxIcon.Junk,
                MailboxIcon.Trash,
                MailboxIcon.Archive,
                MailboxIcon.Folder,
            ),
            rows.map { it.icon },
        )
        assertEquals("the same list as the inbox above", MailFilter(view = null, accountId = 1), rows[0].filter)
        assertEquals(MailFilter(view = null, folderId = 13), rows.last().filter)
    }

    @Test fun `folders that never hold unread mail show their total, others the unread count`() {
        val list = entries(expanded = open(accountSection(1)))
        assertEquals(NavCount(7, CountLevel.Total), list.row("folder:11").count)
        assertEquals(NavCount(3, CountLevel.Total), list.row("folder:12").count)
        assertEquals(NavCount(2, CountLevel.Unread), list.row("folder:13").count)
        assertEquals(NavCount(5, CountLevel.Unread), list.row("account-inbox:1").count)
    }

    private fun folder(id: Long, path: String, delimiter: Char = '/', specialUse: String? = null) =
        Folder(id, 1, path, path.substringAfterLast(delimiter), specialUse = specialUse)

    private fun tree(vararg folders: Folder) = folderTree(folders.toList()).map { (folder, depth) -> folder.path to depth }

    @Test fun `folders inside others follow their parent, one step in`() {
        assertEquals(
            listOf("Home" to 0, "Work" to 0, "Work/Atlas" to 1, "Work/Atlas/2026" to 2, "Work/Zeta" to 1),
            tree(folder(1, "Work/Zeta"), folder(2, "Work/Atlas/2026"), folder(3, "Work"), folder(4, "Work/Atlas"), folder(5, "Home")),
        )
    }

    @Test fun `any delimiter works and a prefix is not a parent`() {
        assertEquals(
            listOf("Work" to 0, "Work.Atlas" to 1, "Workshop" to 0),
            tree(folder(1, "Work", '.'), folder(2, "Work.Atlas", '.'), folder(3, "Workshop", '.')),
        )
    }

    @Test fun `folders in an unlisted parent or in the inbox move up`() {
        assertEquals(
            listOf("INBOX.Travel" to 0, "Work" to 0, "Work.Old.2020" to 1),
            tree(folder(1, "INBOX.Travel", '.'), folder(2, "Work", '.'), folder(3, "Work.Old.2020", '.')),
        )
    }

    @Test fun `special folders stay at the top level wherever the server keeps them`() {
        assertEquals(
            listOf("INBOX/Sent" to 0, "INBOX/Archive" to 0, "INBOX/Archive/2025" to 1, "Projects" to 0),
            tree(
                folder(1, "Projects"),
                folder(2, "INBOX/Archive", specialUse = "\\Archive"),
                folder(3, "INBOX/Archive/2025"),
                folder(4, "INBOX/Sent", specialUse = "\\Sent"),
            ),
        )
    }

    // ---- labels and categories ----

    @Test fun `only pinned labels are listed, named in the interface language`() {
        val en = entries(expanded = allOpen).rows().filter { it.key.startsWith("label:") }
        assertEquals(listOf("Invoices", "Travel and bookings"), en.map { it.title })
        val zh = entries(expanded = allOpen, lang = SearchLang.Zh).rows().filter { it.key.startsWith("label:") }
        assertEquals("发票", zh[0].title)
        assertEquals(MailFilter(view = MailView.All, query = labelQuery("发票")), zh[0].filter)
        // A name with spaces is quoted in the search syntax.
        assertEquals(MailFilter(view = MailView.All, query = "label:\"Travel and bookings\""), en[1].filter)
    }

    @Test fun `a label counter prefers the statistics and a missing color falls back to the theme`() {
        val labels = entries(expanded = allOpen).rows().filter { it.key.startsWith("label:") }
        assertEquals(NavCount(6, CountLevel.Unread), labels[0].count)
        assertNull(labels[1].count)
        assertEquals(Color(0xFF1677FF), labels[0].color)
        assertNull(labels[1].color)
    }

    @Test fun `categories skip important and spam and count unread before total`() {
        val categories = entries(expanded = allOpen).rows().filter { it.key.startsWith("category:") }
        assertEquals(listOf("category:work", "category:finance"), categories.map { it.key })
        assertEquals(MailFilter(view = MailView.All, query = categoryQuery("work")), categories[0].filter)
        assertEquals(NavCount(3, CountLevel.Unread), categories[0].count)
        assertEquals(NavCount(5, CountLevel.Total), categories[1].count)
        assertEquals("finance", categories[1].title)
        assertEquals(Color(0xFFFF8800), categories[1].color)
    }

    @Test fun `counts shorten for a narrow column`() {
        assertEquals("999", shortCount(999, SearchLang.En))
        assertEquals("12.3k", shortCount(12_345, SearchLang.En))
        assertEquals("1.2万", shortCount(12_345, SearchLang.Zh))
    }
}

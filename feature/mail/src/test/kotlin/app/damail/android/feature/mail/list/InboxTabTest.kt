package app.damail.android.feature.mail.list

import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.TAB_PROMOTIONS
import app.damail.android.core.data.settings.TAB_TRANSACTIONS
import app.damail.android.core.data.settings.TAB_UPDATES
import app.damail.android.core.data.settings.withTab
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.CountPair
import app.damail.android.core.model.Folder
import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.Label
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.toQuery
import app.damail.android.feature.mail.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxTabTest {
    private val inbox = MailFilter()
    private val nav =
        MailNav(
            accounts = listOf(AccountSummary(1, "Work", "work@example.com")),
            folders = listOf(Folder(10, 1, "INBOX", "INBOX", specialUse = "\\Inbox"), Folder(11, 1, "Projects", "Projects")),
            stats = MailStats(categories = mapOf("marketing" to CountPair(3, 1))),
            ready = true,
        )
    private val labels = listOf(Label(5, "Travel"), Label(6, "City trips"), Label(7, "Later"))
    private val defaults = inboxTabs(DefaultInboxTabs, labels)
    private val trips = InboxTabSpec("trips", "Trips", categories = setOf("shipping"), labels = setOf(6, 5))
    private val withTrips = inboxTabs(DefaultInboxTabs.withTab(trips), labels)

    private fun List<InboxTab>.tab(id: String) = first { it.id == id }

    private fun row(category: String?, vararg labels: Long) =
        thread("t1").copy(insight = category?.let { InsightBrief(category = it) }, labels = labels.map { LabelBrief(it, "l$it") })

    @Test
    fun `tabs of categories ask the server once, any of them matches`() {
        assertEquals(listOf("category:finance category:shipping"), inbox.toQuery(tab = defaults.tab(TAB_TRANSACTIONS)).searches)
        assertEquals(listOf("category:notification category:social"), inbox.toQuery(tab = defaults.tab(TAB_UPDATES)).searches)
        assertEquals(listOf("category:marketing is:unread"), inbox.toQuery(unreadOnly = true, tab = defaults.tab(TAB_PROMOTIONS)).searches)
        assertEquals("inbox", inbox.toQuery(tab = defaults.tab(TAB_PROMOTIONS)).view)
        assertNull(inbox.toQuery(tab = defaults.tab(TAB_UPDATES)).rules)
    }

    @Test
    fun `every label takes a search of its own, quoted where needed`() {
        assertEquals(
            listOf("category:shipping", "label:Travel", "label:\"City trips\""),
            inbox.toQuery(tab = withTrips.tab("trips")).searches,
        )
        assertEquals(
            listOf("category:shipping is:unread", "label:Travel is:unread", "label:\"City trips\" is:unread"),
            inbox.toQuery(unreadOnly = true, tab = withTrips.tab("trips")).searches,
        )
    }

    @Test
    fun `a label is asked for under a name the search syntax can express, or not claimed at all`() {
        val odd =
            listOf(
                Label(5, "5\" pipes", names = mapOf("en" to "5\" pipes", "zh-CN" to "管道")),
                Label(6, "6\" nails"),
                Label(7, "7\""),
                Label(8, "\"quoted\"name"),
            )
        val tabs = inboxTabs(listOf(InboxTabSpec("x", "X", labels = setOf(5, 6, 7, 8, 9))), odd)
        assertEquals(listOf("label:管道", "label:7\""), tabs.tab("x").searches)
        assertTrue("stays in primary", inbox.toQuery(tab = tabs.first()).accepts(row("work", 6)))
        assertFalse(inbox.toQuery(tab = tabs.first()).accepts(row("work", 5)))
    }

    @Test
    fun `primary is the whole inbox without the other tabs, and keeps mail nobody has sorted yet`() {
        val query = inbox.toQuery(tab = defaults.first())
        assertEquals(listOf<String?>(null), query.searches)
        assertTrue(query.accepts(row(null))) // not analyzed
        assertTrue(query.accepts(row("work", 5)))
        assertTrue(query.accepts(row("trips"))) // a category somebody made up
        assertFalse(query.accepts(row("marketing")))
        assertFalse(query.accepts(row("shipping")))
        assertTrue(inbox.toQuery(tab = InboxTab.All).accepts(row("marketing")))
        assertFalse(inbox.toQuery(tab = withTrips.first()).accepts(row("work", 5)))
    }

    @Test
    fun `a label takes a mail out of the tab of its category`() {
        val query = inbox.toQuery(tab = withTrips.tab(TAB_PROMOTIONS))
        assertEquals(listOf("category:marketing"), query.searches)
        assertTrue(query.accepts(row("marketing", 7)))
        assertFalse(query.accepts(row("marketing", 5)))
        assertTrue(inbox.toQuery(tab = withTrips.tab("trips")).accepts(row("marketing", 5)))
    }

    @Test
    fun `nothing claimed twice, whatever is stored`() {
        val tabs =
            inboxTabs(
                listOf(InboxTabSpec("a", "A", categories = setOf("work"), labels = setOf(5)), trips.copy(categories = setOf("work"))),
                labels,
            )
        assertEquals(listOf("category:work", "label:Travel"), tabs.tab("a").searches)
        assertEquals(listOf("label:\"City trips\""), tabs.tab("trips").searches)
    }

    @Test
    fun `a tab with nothing left finds nothing, and never the copy of the whole inbox`() {
        val query = inbox.toQuery(tab = inboxTabs(listOf(InboxTabSpec("x", "X", labels = setOf(99))), labels).tab("x"))
        assertTrue(query.searches.isEmpty())
        assertNotEquals(inbox.toQuery().cacheKey, query.cacheKey)
    }

    @Test
    fun `a tab is the same as long as the same mail is in it`() {
        val renamed = inboxTabs(DefaultInboxTabs.withTab(trips.copy(name = "Journeys")), labels)
        assertEquals(withTrips, renamed)
        // A label more in one tab: the others have to leave its mail out from now on.
        val more = inboxTabs(DefaultInboxTabs.withTab(trips.copy(labels = setOf(5, 6, 7))), labels)
        assertTrue(more.filter { it.id != TAB_ALL }.none { it in withTrips })
        // A category more: only that tab, the one that had it, and "Primary".
        val category = inboxTabs(DefaultInboxTabs.withTab(trips.copy(categories = setOf("shipping", "work"))), labels)
        assertEquals(setOf(TAB_PRIMARY, "trips"), category.filter { it !in withTrips }.map { it.id }.toSet())
    }

    @Test
    fun `a mailbox list stays in its inbox when a tab or the unread filter adds search text`() {
        val mailbox = MailFilter(view = null, accountId = 1)
        assertNull(mailbox.toQuery().view)
        assertEquals("inbox", mailbox.toQuery(tab = defaults.tab(TAB_UPDATES)).view)
        assertEquals("inbox", mailbox.toQuery(tab = withTrips.first()).view) // it looks for labels
        assertEquals("inbox", mailbox.toQuery(unreadOnly = true).view)
        // A folder names its place itself, and a search is meant to look everywhere.
        assertNull(MailFilter(view = null, folderId = 11).toQuery(unreadOnly = true).view)
        assertNull(MailFilter(view = null, accountId = 1, query = "invoice").toQuery(unreadOnly = true).view)
    }

    @Test
    fun `every tab has its own cache entry, and another one under other rules`() {
        val others = inboxTabs(DefaultInboxTabs.withTab(trips.copy(labels = setOf(5))), labels)
        val keys = (withTrips + defaults + others).distinct().flatMap { tab -> listOf(false, true).map { inbox.toQuery(it, tab).cacheKey } }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals("threads:inbox:::", inbox.toQuery(tab = InboxTab.All).cacheKey)
        assertEquals("threads:inbox::::-finance,marketing,notification,shipping,social", inbox.toQuery(tab = defaults.first()).cacheKey)
        assertEquals(
            "threads:inbox::::-finance,marketing,notification,shipping,social,#5,#6",
            inbox.toQuery(tab = withTrips.first()).cacheKey,
        )
        assertEquals("threads:inbox:::category:marketing:~*/5,6", inbox.toQuery(tab = withTrips.tab(TAB_PROMOTIONS)).cacheKey)
        assertEquals("threads:inbox:::category:marketing", inbox.toQuery(tab = defaults.tab(TAB_PROMOTIONS)).cacheKey)
    }

    @Test
    fun `only inboxes have tabs, and only when something has been categorized`() {
        assertTrue(hasInboxTabs(inbox, nav))
        assertTrue(hasInboxTabs(MailFilter(view = null, accountId = 1), nav))
        assertTrue(hasInboxTabs(MailFilter(view = null, folderId = 10), nav))
        assertFalse(hasInboxTabs(MailFilter(view = null, folderId = 11), nav))
        assertFalse(hasInboxTabs(MailFilter(view = MailView.Starred), nav))
        assertFalse(hasInboxTabs(MailFilter(view = MailView.Inbox, query = "category:work"), nav))
        assertFalse(hasInboxTabs(inbox, MailNav(stats = MailStats(categories = mapOf("work" to CountPair(0, 0))))))
        assertFalse(hasInboxTabs(inbox, MailNav()))
    }
}

package app.damail.android.feature.mail.list

import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.CountPair
import app.damail.android.core.model.Folder
import app.damail.android.core.model.InsightBrief
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.toQuery
import app.damail.android.feature.mail.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `three tabs ask the server for their categories, any of them matches`() {
        assertEquals("category:finance category:shipping", inbox.toQuery(tab = InboxTab.Transactions).q)
        assertEquals("category:notification category:social", inbox.toQuery(tab = InboxTab.Updates).q)
        assertEquals("category:marketing is:unread", inbox.toQuery(unreadOnly = true, tab = InboxTab.Promotions).q)
        assertEquals("inbox", inbox.toQuery(tab = InboxTab.Promotions).view)
        assertTrue(inbox.toQuery(tab = InboxTab.Updates).without.isEmpty())
    }

    @Test
    fun `primary is the whole inbox without the other tabs, and keeps mail nobody has sorted yet`() {
        val query = inbox.toQuery(tab = InboxTab.Primary)
        assertNull(query.q)
        assertEquals(setOf("finance", "shipping", "notification", "social", "marketing"), query.without)
        fun of(category: String?) = thread("t1").copy(insight = category?.let { InsightBrief(category = it) })
        assertTrue(query.accepts(thread("t1"))) // not analyzed
        assertTrue(query.accepts(of("work")))
        assertTrue(query.accepts(of("trips"))) // a category somebody made up
        assertFalse(query.accepts(of("marketing")))
        assertFalse(query.accepts(of("shipping")))
        assertTrue(inbox.toQuery(tab = InboxTab.All).accepts(of("marketing")))
    }

    @Test
    fun `a mailbox list stays in its inbox when a tab or the unread filter adds search text`() {
        val mailbox = MailFilter(view = null, accountId = 1)
        assertNull(mailbox.toQuery().view)
        assertEquals("inbox", mailbox.toQuery(tab = InboxTab.Updates).view)
        assertEquals("inbox", mailbox.toQuery(unreadOnly = true).view)
        // A folder names its place itself, and a search is meant to look everywhere.
        assertNull(MailFilter(view = null, folderId = 11).toQuery(unreadOnly = true).view)
        assertNull(MailFilter(view = null, accountId = 1, query = "invoice").toQuery(unreadOnly = true).view)
    }

    @Test
    fun `every tab has its own cache entry`() {
        val keys = InboxTab.entries.flatMap { tab -> listOf(false, true).map { inbox.toQuery(it, tab).cacheKey } }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals("threads:inbox:::", inbox.toQuery(tab = InboxTab.All).cacheKey)
        assertEquals("threads:inbox::::-finance,marketing,notification,shipping,social", inbox.toQuery(tab = InboxTab.Primary).cacheKey)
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

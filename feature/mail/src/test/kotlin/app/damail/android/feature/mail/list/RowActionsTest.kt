package app.damail.android.feature.mail.list

import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.joinQuery
import app.damail.android.feature.mail.data.toQuery
import app.damail.android.feature.mail.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RowActionsTest {
    private val nav =
        MailNav(
            accounts = listOf(
                AccountSummary(1, "Work", "work@example.com", inboxUnread = 3),
                AccountSummary(2, "Home", "home@example.com", enabled = false),
            ),
            folders =
            listOf(
                Folder(10, 1, "INBOX", "INBOX", "\\Inbox", unreadCount = 3),
                Folder(11, 1, "Trash", "Trash", "\\Trash"),
                Folder(12, 1, "Junk", "Junk", "\\Junk"),
                Folder(13, 2, "Projects", "Projects", null),
            ),
            stats = MailStats(unreadTotal = 9, importantUnread = 2),
            ready = true,
        )

    @Test
    fun `optimistic removal and in-place changes leave other rows alone`() {
        val rows = listOf(thread("a", unread = true), thread("b", unread = true), thread("c", flagged = true))
        val read = applyOptimistic(rows, setOf("a"), RowAction.Read)
        assertFalse(read[0].unread)
        assertSame(rows[1], read[1])
        assertSame(rows[2], read[2])
        assertEquals(listOf("b", "c"), applyOptimistic(rows, setOf("a"), RowAction.Archive).map { it.threadId })
        assertEquals(listOf("c"), applyOptimistic(rows, setOf("a", "b"), RowAction.Trash).map { it.threadId })
        assertTrue(applyOptimistic(rows, setOf("a"), RowAction.Unread)[0].unread)
        assertFalse(applyOptimistic(rows, setOf("c"), RowAction.Unstar)[2].flagged)
        // already in the wanted state: same instance, no recomposition
        assertSame(rows[2], applyOptimistic(rows, setOf("c"), RowAction.Star)[2])
    }

    @Test
    fun `only junk lacks a thread endpoint`() {
        assertEquals(listOf(RowAction.Junk), RowAction.entries.filter { it.threadAction == null })
        assertTrue(RowAction.Archive.removesRow && RowAction.Junk.removesRow && !RowAction.Read.removesRow)
        assertTrue(RowAction.DismissNeedsReply.changesMembership && !RowAction.Star.changesMembership)
    }

    @Test
    fun `list context decides which actions apply`() {
        val inbox = listContext(MailFilter(), nav)
        assertTrue(inbox.canArchive && !inbox.inTrash && !inbox.inJunk && !inbox.scopedToSingle && inbox.canSync)
        assertNull(inbox.syncAccountId)

        val trash = listContext(MailFilter(view = null, folderId = 11), nav)
        assertTrue(trash.inTrash && !trash.canArchive)
        assertEquals(1L, trash.syncAccountId)

        val junkFolder = listContext(MailFilter(view = null, folderId = 12), nav)
        assertTrue(junkFolder.inJunk && !junkFolder.canArchive)
        assertTrue(listContext(MailFilter(view = MailView.Junk), nav).inJunk)

        assertFalse(listContext(MailFilter(view = MailView.Sent), nav).canArchive)
        assertFalse(listContext(MailFilter(view = null, folderId = 13), nav).canArchive) // custom folder
        assertTrue(listContext(MailFilter(view = null, folderId = 10), nav).canArchive) // an inbox folder

        val homeAccount = listContext(MailFilter(view = null, accountId = 2), nav)
        assertTrue(homeAccount.scopedToSingle)
        assertFalse(homeAccount.canSync) // disabled mailbox
    }

    @Test
    fun `unread filter is hidden where it is pointless`() {
        assertTrue(listContext(MailFilter(), nav).canFilterUnread)
        assertFalse(listContext(MailFilter(view = MailView.Unread), nav).canFilterUnread)
        assertFalse(listContext(MailFilter(view = MailView.Sent), nav).canFilterUnread)
        assertFalse(listContext(MailFilter(view = MailView.All, query = "is:unread from:a"), nav).canFilterUnread)
        assertTrue(listContext(MailFilter(view = null, accountId = 1), nav).canFilterUnread)
    }

    @Test
    fun `known unread counts and mark-all-read availability`() {
        assertEquals(3, unreadCount(MailFilter(), nav))
        assertEquals(2, unreadCount(MailFilter(view = MailView.Important), nav))
        assertEquals(3, unreadCount(MailFilter(view = null, folderId = 10), nav))
        assertNull(unreadCount(MailFilter(view = MailView.Starred), nav))
        assertTrue(canMarkAllRead(MailFilter(), nav))
        assertFalse(canMarkAllRead(MailFilter(view = MailView.Sent), nav))
        assertFalse(canMarkAllRead(MailFilter(view = null, folderId = 11), nav))
    }

    @Test
    fun `filters become thread queries`() {
        val query = MailFilter(view = MailView.All, accountId = 3, query = "category:work").toQuery(unreadOnly = true)
        assertEquals("all", query.view)
        assertEquals(3L, query.accountId)
        assertEquals(listOf("category:work is:unread"), query.searches)
        assertNull(MailFilter(view = null).toQuery().view)
        assertNull(joinQuery(null, "  ", ""))
    }
}

package app.damail.android.feature.reader

import app.damail.android.core.model.Folder
import app.damail.android.core.model.Insight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadEditsTest {
    @Test fun `folders sort system first in the usual order, then by name`() {
        fun f(id: Long, path: String, special: String? = null) = Folder(id, 1, path, path, specialUse = special)
        val sorted =
            listOf(
                f(1, "Zeta"),
                f(2, "Trash", "\\Trash"),
                f(3, "alpha"),
                f(4, "Sent", "\\Sent"),
                f(5, "INBOX"),
                f(6, "Junk", "\\Junk"),
                f(7, "Archive", "\\Archive"),
            )
                .sortedForMoving()
                .map { it.path }
        assertEquals(listOf("INBOX", "Sent", "Archive", "Junk", "Trash", "alpha", "Zeta"), sorted)
    }

    @Test fun `reusing keeps unchanged message instances and replaces changed ones`() {
        val previous = thread(message(1), message(2))
        val next = thread(message(1), message(2, flagged = true), message(3))
        val merged = next.reusing(previous)
        assertSame(previous.messages[0], merged.messages[0])
        assertFalse(previous.messages[1] === merged.messages[1])
        assertEquals(3, merged.messages.size)
        assertSame(next, next.reusing(null))
    }

    @Test fun `flag and read edits touch only the given messages`() {
        val t = thread(message(1), message(2), message(3))
        val starred = t.withFlagged(listOf(2), true)
        assertEquals(listOf(false, true, false), starred.messages.map { it.flagged })
        assertEquals(listOf(true, false, true), t.withSeen(listOf(2), false).messages.map { it.seen })
        assertTrue(starred.withFlagged(listOf(2), false).messages.none { it.flagged })
    }

    @Test fun `dismissing needs-reply only changes messages that have an insight`() {
        val t = thread(message(1, insight = Insight(needsReply = true)), message(2))
        val dismissed = t.withReplyDismissed(listOf(1, 2), true)
        assertFalse(dismissed.messages[0].insight!!.needsReply)
        assertTrue(dismissed.messages[0].insight!!.replyDismissed)
        assertNull(dismissed.messages[1].insight)
    }

    @Test fun `folder predicates follow the special-use flag or the inbox name`() {
        assertTrue(message(1, folder = "INBOX", special = null).inInbox)
        assertTrue(message(1, folder = "Posteingang", special = "\\Inbox").inInbox)
        assertFalse(message(1, folder = "Work", special = null).inInbox)
        assertTrue(message(1, folder = "Spam", special = "\\Junk").inJunk)
        assertTrue(message(1, folder = "Bin", special = "\\Trash").inTrash)
    }

    @Test fun `own messages are those in sent or from the mailbox address`() {
        assertTrue(message(1, folder = "Sent", special = "\\Sent").isOwn)
        assertTrue(message(1, from = "ME@local.test").isOwn)
        assertFalse(message(1, from = "other@example.com").isOwn)
    }
}

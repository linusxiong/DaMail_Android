package app.damail.android.feature.mail.list

import app.damail.android.core.model.MailView
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.isInbox

/** What a swipe, the selection bar or a menu can do to threads in the list. */
enum class RowAction(
    /** Endpoint action; null when the thread endpoint has no equivalent (junk). */
    val threadAction: ThreadAction?,
    /** The thread leaves the current list. */
    val removesRow: Boolean = false,
) {
    Read(ThreadAction.Read),
    Unread(ThreadAction.Unread),
    Star(ThreadAction.Star),
    Unstar(ThreadAction.Unstar),
    Archive(ThreadAction.Archive, removesRow = true),
    Inbox(ThreadAction.Inbox, removesRow = true),
    Trash(ThreadAction.Trash, removesRow = true),
    Delete(ThreadAction.Delete, removesRow = true),
    Junk(null, removesRow = true),
    DismissNeedsReply(ThreadAction.DismissNeedsReply),
    RestoreNeedsReply(ThreadAction.RestoreNeedsReply),
    ;

    /** Changes which lists the thread belongs to even though it stays in this one. */
    val changesMembership: Boolean get() = removesRow || this == DismissNeedsReply || this == RestoreNeedsReply
}

/** Local effect of [action] on the rows in [ids], applied before the server answers. Unchanged rows keep their instance. */
internal fun applyOptimistic(items: List<ThreadSummary>, ids: Set<String>, action: RowAction): List<ThreadSummary> {
    if (action.removesRow) return items.filterNot { it.threadId in ids }
    return items.map { t -> if (t.threadId in ids) t.withAction(action) else t }
}

private fun ThreadSummary.withAction(action: RowAction): ThreadSummary = when (action) {
    RowAction.Read -> if (unread) copy(unread = false) else this

    RowAction.Unread -> if (!unread) copy(unread = true) else this

    RowAction.Star -> if (!flagged) copy(flagged = true) else this

    RowAction.Unstar -> if (flagged) copy(flagged = false) else this

    RowAction.DismissNeedsReply ->
        if (hasNeedsReply || insight?.needsReply == true) {
            copy(
                hasNeedsReply = false,
                hasReplyDismissed = true,
                insight = insight?.copy(needsReply = false, replyDismissed = true),
            )
        } else {
            this
        }

    RowAction.RestoreNeedsReply ->
        if (hasReplyDismissed || insight?.replyDismissed == true) {
            copy(
                hasNeedsReply = true,
                hasReplyDismissed = false,
                insight = insight?.copy(needsReply = true, replyDismissed = false),
            )
        } else {
            this
        }

    else -> this
}

/** Facts about the current list that decide which actions make sense. */
data class ListContext(
    val inTrash: Boolean = false,
    val inJunk: Boolean = false,
    /** Archive only moves messages out of an inbox, so it is pointless in sent, waiting, trash and junk lists. */
    val canArchive: Boolean = true,
    /** A single mailbox or folder: rows do not name their mailbox and sync targets that mailbox. */
    val scopedToSingle: Boolean = false,
    /** Mailbox to sync from this list; null syncs all enabled mailboxes. */
    val syncAccountId: Long? = null,
    val canSync: Boolean = false,
    /** Unread-only toggle: pointless where the list is unread-only (or own mail) already. */
    val canFilterUnread: Boolean = true,
) {
    /** Special use of the folder whose messages a move from this list is about; null: wherever they are. */
    val movesOutOf: String?
        get() = if (inTrash) {
            MailNav.TRASH
        } else if (inJunk) {
            MailNav.JUNK
        } else {
            null
        }
}

private val UNREAD_CONDITION = Regex("(^|\\s)is:unread\\b")

fun listContext(filter: MailFilter, nav: MailNav): ListContext {
    val folder = filter.folderId?.let { nav.folderById[it] }
    val inTrash = folder?.specialUse == MailNav.TRASH
    val inJunk = if (folder != null) folder.specialUse == MailNav.JUNK else filter.accountId == null && filter.view == MailView.Junk
    val canArchive =
        !inTrash &&
            !inJunk &&
            if (folder != null) folder.isInbox() else filter.view != MailView.Sent && filter.view != MailView.Waiting
    val scoped = filter.accountId != null || filter.folderId != null
    val accountId = filter.accountId ?: folder?.accountId
    val canSync = if (scoped) nav.accountById[accountId]?.enabled == true else nav.accounts.any { it.enabled }
    val canFilterUnread =
        !UNREAD_CONDITION.containsMatchIn(filter.query.orEmpty()) &&
            (scoped || filter.view !in setOf(MailView.Unread, MailView.Sent, MailView.Waiting))
    return ListContext(
        inTrash = inTrash,
        inJunk = inJunk,
        canArchive = canArchive,
        scopedToSingle = scoped,
        syncAccountId = if (scoped) accountId else null,
        canSync = canSync,
        canFilterUnread = canFilterUnread,
    )
}

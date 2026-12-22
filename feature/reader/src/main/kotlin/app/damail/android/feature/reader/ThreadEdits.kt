package app.damail.android.feature.reader

import app.damail.android.core.model.Folder
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.Translation

/*
 * Local edits applied to the displayed thread right after the server accepted a change (or before,
 * for optimistic updates). Plain functions so the ViewModel tests can assert on them.
 */

internal fun MailThread.map(ids: Collection<Long>, edit: (MessageDetail) -> MessageDetail): MailThread {
    val targets = ids.toSet()
    return copy(messages = messages.map { if (it.id in targets) edit(it) else it })
}

internal fun MailThread.withSeen(ids: Collection<Long>, seen: Boolean) = map(ids) { it.copy(seen = seen) }

internal fun MailThread.withFlagged(ids: Collection<Long>, flagged: Boolean) = map(ids) { it.copy(flagged = flagged) }.let {
    // The flag on merged copies in other mailboxes is the server's business; only our own messages change here.
    if (!flagged) it.copy(copiesFlagged = false) else it
}

internal fun MailThread.withReplyDismissed(ids: Collection<Long>, dismissed: Boolean) = map(ids) { m ->
    val insight = m.insight ?: return@map m
    m.copy(insight = insight.copy(needsReply = !dismissed, replyDismissed = dismissed))
}

internal fun MailThread.withTranslation(id: Long, translation: Translation?) = map(listOf(id)) { it.copy(translation = translation) }

internal fun MailThread.withLabels(id: Long, labels: List<LabelBrief>) = map(listOf(id)) { it.copy(labels = labels) }

internal fun MailThread.withFollowUp(id: Long, followUp: FollowUpBrief?) = map(listOf(id)) { it.copy(followUp = followUp) }

/**
 * Reuses the instances of messages that did not change, so a refresh that brings the same data
 * does not recompose (or reload the WebView of) every card.
 */
internal fun MailThread.reusing(previous: MailThread?): MailThread {
    if (previous == null) return this
    val old = previous.messages.associateBy { it.id }
    return copy(messages = messages.map { n -> old[n.id]?.takeIf { it == n } ?: n })
}

internal val MessageDetail.inInbox: Boolean get() = folderSpecialUse == INBOX || folder.equals("INBOX", ignoreCase = true)
internal val MessageDetail.inJunk: Boolean get() = folderSpecialUse == JUNK
internal val MessageDetail.inTrash: Boolean get() = folderSpecialUse == TRASH

/** Sent by the user (these are the messages a follow-up reminder can be set on). */
internal val MessageDetail.isOwn: Boolean
    get() = folderSpecialUse == SENT || (!from.address.isNullOrBlank() && from.address.equals(accountEmail, ignoreCase = true))

private const val INBOX = "\\Inbox"
internal const val JUNK = "\\Junk"
internal const val TRASH = "\\Trash"
private const val SENT = "\\Sent"

private val FOLDER_ORDER = listOf("\\Inbox", "\\Sent", "\\Drafts", "\\Archive", "\\All", "\\Flagged", "\\Junk", "\\Trash")

/** System folders first in the usual order, then the user's own by name. */
internal fun List<Folder>.sortedForMoving(): List<Folder> = sortedWith(
    compareBy<Folder> { f ->
        when {
            f.path.equals("INBOX", ignoreCase = true) -> 0
            else -> FOLDER_ORDER.indexOf(f.specialUse).let { if (it < 0) FOLDER_ORDER.size else it }
        }
    }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
)

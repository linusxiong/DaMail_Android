package app.damail.android.feature.settings.notifications

import app.damail.android.core.model.ThreadSummary
import java.time.Duration
import java.time.Instant

/**
 * What the previous background check saw in the inbox.
 * [watermark] is the highest `latestMessageId`; [notified] holds recently seen thread ids (newest
 * first), including the copies the server merged into them.
 */
data class NewMailState(val watermark: Long, val notified: List<String>)

/** One notification worth of mail: the raw sender and subject, localized fallbacks are the notifier's job. */
data class NewMail(val threadId: String, val sender: String, val subject: String)

data class Detection(val state: NewMailState, val fresh: List<NewMail>)

/**
 * Decides which inbox threads are new since the last check (ADR 0007). Pure, so it is unit tested.
 *
 * - The first check for a user only records a baseline and never notifies old mail.
 * - A thread is new when it is unread, its latest message id is above the watermark and its date is
 *   recent (mailboxes added later back-fill old mail with fresh ids; that must not notify).
 * - The server merges the same mail received by several mailboxes into one row and lists the other
 *   thread ids in `copyThreadIds`. A row that is a copy of something already notified (or of
 *   another row in the same batch) is skipped. A new reply in an already notified thread is not a
 *   copy and does notify again.
 */
object NewMailDetector {
    val MAX_AGE: Duration = Duration.ofDays(3)
    const val MAX_REMEMBERED = 200

    fun detect(previous: NewMailState?, inbox: List<ThreadSummary>, now: Instant, maxAge: Duration = MAX_AGE): Detection {
        val watermark = maxOf(previous?.watermark ?: 0L, inbox.maxOfOrNull { it.latestMessageId } ?: 0L)
        if (previous == null) {
            return Detection(NewMailState(watermark, remembered(emptyList(), inbox.flatMap(::idsOf))), emptyList())
        }
        val oldest = now.minus(maxAge)
        val seen = previous.notified.toHashSet()
        val claimed = HashSet<String>()
        val added = ArrayList<String>()
        val fresh = ArrayList<NewMail>()
        for (thread in inbox) {
            if (!thread.unread || thread.latestMessageId <= previous.watermark) continue
            val date = runCatching { Instant.parse(thread.lastDate) }.getOrNull() ?: continue
            if (date.isBefore(oldest)) continue
            val ids = idsOf(thread)
            val copy =
                thread.threadId in claimed ||
                    thread.copyThreadIds.any { it in claimed } ||
                    (thread.threadId !in seen && thread.copyThreadIds.any { it in seen })
            claimed += ids
            added += ids
            if (copy) continue
            fresh += NewMail(thread.threadId, senderOf(thread), thread.subject.trim())
        }
        return Detection(NewMailState(watermark, remembered(previous.notified, added)), fresh)
    }

    private fun idsOf(thread: ThreadSummary): List<String> = listOf(thread.threadId) + thread.copyThreadIds

    private fun senderOf(thread: ThreadSummary): String =
        thread.from.name?.trim()?.takeIf { it.isNotEmpty() } ?: thread.from.address?.trim().orEmpty()

    private fun remembered(old: List<String>, added: List<String>): List<String> = (added + old).distinct().take(MAX_REMEMBERED)
}

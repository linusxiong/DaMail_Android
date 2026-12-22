package app.damail.android.feature.mail.data

import app.damail.android.core.model.MailView
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.list.InboxTab

/** The parameters GET /api/v1/threads (and POST /threads/mark-read) take; also names the cache entry. */
data class ThreadQuery(
    val view: String? = null,
    val accountId: Long? = null,
    val folderId: Long? = null,
    val q: String? = null,
    /** Categories the server's answer is stripped of on this side ([accepts]); its search syntax cannot exclude them. */
    val without: Set<String> = emptySet(),
) {
    /** `threads:<view>:<account>:<folder>:<q>` (docs/spec/architecture.md), plus `:-<categories>` for a stripped list. */
    val cacheKey: String
        get() =
            "threads:${view.orEmpty()}:${accountId ?: ""}:${folderId ?: ""}:${q.orEmpty()}" +
                if (without.isEmpty()) "" else ":-${without.sorted().joinToString(",")}"

    /** Mail that has not been analyzed (no category yet) always stays. */
    fun accepts(thread: ThreadSummary): Boolean = without.isEmpty() || thread.insight?.category !in without
}

/** Search syntax that narrows a list to unread mail only (web uses the same trick). */
const val UNREAD_QUERY = "is:unread"

/** Joins search conditions with single spaces; null when there is nothing left. */
fun joinQuery(vararg parts: String?): String? =
    parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString(" ").ifEmpty { null }

fun MailFilter.toQuery(unreadOnly: Boolean = false, tab: InboxTab = InboxTab.All): ThreadQuery {
    val narrowed = joinQuery(tab.query, UNREAD_QUERY.takeIf { unreadOnly })
    // A mailbox list without a view is its inbox, but as soon as there is search text the server looks in every folder.
    val impliedInbox = narrowed != null && view == null && folderId == null && query.isNullOrBlank()
    return ThreadQuery(
        view = if (impliedInbox) MailView.Inbox.wire else view?.wire,
        accountId = accountId,
        folderId = folderId,
        q = joinQuery(query, narrowed),
        without = tab.without,
    )
}

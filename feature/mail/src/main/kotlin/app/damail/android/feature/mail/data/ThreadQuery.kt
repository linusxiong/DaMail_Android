package app.damail.android.feature.mail.data

import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.tabOf
import app.damail.android.core.model.MailView
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.list.InboxTab

/** Which tab over an inbox a conversation is in, as far as its row says (ADR 0029). [own]: the tab of the list; null: "Primary". */
data class TabRules(
    val own: String?,
    /** What every tab claims, in the order of the tabs; their looks are left out. */
    val tabs: List<InboxTabSpec>,
    /** The searches behind the labels of [own], or for "Primary" behind all claimed ones. */
    val labelSearches: Map<Long, String> = emptyMap(),
) {
    fun tabOf(thread: ThreadSummary): InboxTabSpec? = tabs.tabOf(thread.insight?.category, thread.labels.map { it.id })

    /** Mail that has not been analyzed (no category yet) is in "Primary", unless it has a label. */
    fun accepts(thread: ThreadSummary): Boolean = tabOf(thread)?.id == own

    /** Everything about these rules that decides which rows a list keeps. */
    internal val key: String
        get() =
            if (own == null) {
                "-" + (tabs.flatMap { it.categories }.sorted() + tabs.flatMap { it.labels }.sorted().map { "#$it" }).joinToString(",")
            } else {
                "~" + tabs.joinToString("/") { tab -> (if (tab.id == own) "*" else "") + tab.labels.sorted().joinToString(",") }
            }
}

/** The parameters GET /api/v1/threads (and POST /threads/mark-read) take; also names the cache entry. */
data class ThreadQuery(
    val view: String? = null,
    val accountId: Long? = null,
    val folderId: Long? = null,
    /** Search texts, null for none. A conversation that matches any of them is in the list; an empty list finds nothing. */
    val searches: List<String?> = listOf(null),
    /** The answers also hold rows of other tabs, which are dropped here; null: every row belongs to the list. */
    val rules: TabRules? = null,
) {
    /** `threads:<view>:<account>:<folder>:<q>`, plus the rules for a list that drops rows (docs/spec/architecture.md). */
    val cacheKey: String
        get() =
            "threads:${view.orEmpty()}:${accountId ?: ""}:${folderId ?: ""}:" +
                (if (searches.isEmpty()) "!" else searches.joinToString("|") { it.orEmpty() }) +
                rules?.let { ":${it.key}" }.orEmpty()

    /** Whether the row of [thread] says that it belongs here. */
    fun accepts(thread: ThreadSummary): Boolean = rules == null || rules.accepts(thread)
}

/** Search syntax that narrows a list to unread mail only (web uses the same trick). */
const val UNREAD_QUERY = "is:unread"

/** Joins search conditions with single spaces; null when there is nothing left. */
fun joinQuery(vararg parts: String?): String? =
    parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString(" ").ifEmpty { null }

fun MailFilter.toQuery(unreadOnly: Boolean = false, tab: InboxTab = InboxTab.All): ThreadQuery {
    val unread = UNREAD_QUERY.takeIf { unreadOnly }
    val rules = tab.rules.takeIf { tab.mixed }
    // A mailbox list without a view is its inbox, but as soon as there is search text the server looks in every folder.
    val searching = unread != null || tab.searches != null || rules != null
    val impliedInbox = searching && view == null && folderId == null && query.isNullOrBlank()
    return ThreadQuery(
        view = if (impliedInbox) MailView.Inbox.wire else view?.wire,
        accountId = accountId,
        folderId = folderId,
        searches = (tab.searches ?: listOf(null)).map { joinQuery(query, it, unread) },
        rules = rules?.copy(labelSearches = rules.labelSearches.mapValues { (_, search) -> joinQuery(search, unread).orEmpty() }),
    )
}

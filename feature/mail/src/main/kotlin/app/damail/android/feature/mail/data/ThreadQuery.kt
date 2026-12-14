package app.damail.android.feature.mail.data

import app.damail.android.core.ui.navigation.MailFilter

/** The parameters GET /api/v1/threads (and POST /threads/mark-read) take; also names the cache entry. */
data class ThreadQuery(val view: String? = null, val accountId: Long? = null, val folderId: Long? = null, val q: String? = null) {
    /** `threads:<view>:<account>:<folder>:<q>` (docs/spec/architecture.md). */
    val cacheKey: String get() = "threads:${view.orEmpty()}:${accountId ?: ""}:${folderId ?: ""}:${q.orEmpty()}"
}

/** Search syntax that narrows a list to unread mail only (web uses the same trick). */
const val UNREAD_QUERY = "is:unread"

/** Joins search conditions with single spaces; null when there is nothing left. */
fun joinQuery(vararg parts: String?): String? =
    parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.joinToString(" ").ifEmpty { null }

fun MailFilter.toQuery(unreadOnly: Boolean = false): ThreadQuery =
    ThreadQuery(view = view?.wire, accountId = accountId, folderId = folderId, q = joinQuery(query, UNREAD_QUERY.takeIf { unreadOnly }))

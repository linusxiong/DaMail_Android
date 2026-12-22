package app.damail.android.feature.mail.list

import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadPage
import app.damail.android.feature.mail.data.ThreadQuery

/** What [ThreadListController] needs from the data layer; the repository implements it, tests fake it. */
interface ThreadSource {
    /** First page last seen for [query], if any (ADR 0004). */
    suspend fun cachedPage(query: ThreadQuery): ThreadPage?

    /**
     * One page from the server, unfiltered: with [ThreadQuery.without] the caller drops the rows it does not want. The
     * first page (no [cursor]) of any other query is also written to the cache.
     */
    suspend fun page(query: ThreadQuery, cursor: String?): ThreadPage

    /** Writes the first page after local changes so the next cold start does not show stale rows. */
    suspend fun cachePage(query: ThreadQuery, page: ThreadPage)

    /** Applies [action] to the threads. [threadIds] already contains the merged copies. */
    suspend fun batch(threadIds: List<String>, action: ThreadAction)

    /** Moves the threads' messages to the junk folder (no thread-level endpoint exists). */
    suspend fun junk(threadIds: List<String>)

    /**
     * Moves the threads' messages to [folderId], a folder of their mailbox. [within]: only the messages in a folder of
     * that special use (the list shows junk or trash); null moves all but sent, junk and trashed ones.
     */
    suspend fun move(threadIds: List<String>, folderId: Long, within: String? = null)

    /** Marks everything unread in [query]'s scope as read; returns how many messages changed. */
    suspend fun markRead(query: ThreadQuery): Int

    /** Whether [query] has any unread thread. */
    suspend fun hasUnread(query: ThreadQuery): Boolean

    /** Reloads accounts, folders, labels, categories and counters; skipped if done less than [minAgeMillis] ago. */
    suspend fun refreshNav(minAgeMillis: Long = 0)

    /** Starts a server-side sync of one mailbox, or of all when [accountId] is null. */
    suspend fun sync(accountId: Long?)
}

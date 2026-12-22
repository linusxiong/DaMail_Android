package app.damail.android.feature.mail

import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.network.DamailException
import app.damail.android.feature.mail.data.SortedPage
import app.damail.android.feature.mail.data.ThreadPager
import app.damail.android.feature.mail.data.ThreadQuery
import app.damail.android.feature.mail.list.ThreadSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Synthetic data only (docs/spec/testing.md): example.com addresses and made-up subjects. */
fun thread(
    id: String,
    lastDate: String = "2026-12-14T10:00:00.000Z",
    latestId: Long = id.filter { it.isDigit() }.toLongOrNull() ?: 1,
    unread: Boolean = false,
    flagged: Boolean = false,
    copies: List<String> = emptyList(),
) = ThreadSummary(
    threadId = id,
    latestMessageId = latestId,
    subject = "Subject $id",
    lastDate = lastDate,
    unread = unread,
    flagged = flagged,
    copyThreadIds = copies,
)

/** Newest first, one minute apart: t1 is the newest. */
fun threads(count: Int, from: Int = 1, unread: Boolean = false): List<ThreadSummary> = (from until from + count).map { i ->
    thread(
        "t$i",
        lastDate = "2026-12-14T%02d:%02d:00.000Z".format((23 - i / 60).coerceAtLeast(0), 59 - i % 60),
        latestId = 1000L - i,
        unread = unread,
    )
}

/** In-memory stand-in for the Room table. */
class FakeCacheDao : CacheDao {
    private val rows = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

    override suspend fun get(key: String): CacheEntry? = rows.value[key]

    override fun observe(key: String): Flow<CacheEntry?> = rows.map { it[key] }

    override suspend fun put(entry: CacheEntry) {
        rows.value = rows.value + (entry.key to entry)
    }

    override suspend fun delete(key: String) {
        rows.value = rows.value - key
    }

    override suspend fun deletePrefix(prefix: String) {
        rows.value = rows.value.filterKeys { !it.startsWith(prefix) }
    }

    override suspend fun deleteOlderThan(before: Long) {
        rows.value = rows.value.filterValues { it.updatedAt >= before }
    }

    override suspend fun clear() {
        rows.value = emptyMap()
    }

    val keys: Set<String> get() = rows.value.keys
}

/** Scripted [ThreadSource]: pages by cursor, optional failures, and a log of what was asked. The pages go through the real [ThreadPager]. */
class FakeThreadSource : ThreadSource {
    var cached: ThreadPage? = null

    /** With this on, what was written to the cache is found there again. */
    var remembers = false
    val pages = mutableMapOf<String?, ThreadPage>()

    /** Answers by search text, cursor and limit instead of [pages]. */
    var answer: ((String?, String?, Int) -> ThreadPage)? = null

    /** The page with this cursor fails. */
    var failAt: String? = null
    var pageFailure: Throwable? = null
    var batchFailure: Throwable? = null
    var markReadCount = 0

    /** Pages asked for from now on are answered as of then, but arrive when this is completed. */
    var pageDelivery: CompletableDeferred<Unit>? = null

    /** What is done to threads (batch, junk, move) gets its answer when this is completed. */
    var actionDelivery: CompletableDeferred<Unit>? = null

    /** Every request with its cursor; [searches] are the search texts of the same ones. */
    val pageRequests = mutableListOf<Pair<ThreadQuery, String?>>()
    val searches = mutableListOf<String?>()
    val batches = mutableListOf<Pair<List<String>, ThreadAction>>()
    val junked = mutableListOf<List<String>>()
    val moves = mutableListOf<Pair<List<String>, Long>>()
    val markReads = mutableListOf<ThreadQuery>()
    val cachedWrites = mutableListOf<Pair<ThreadQuery, ThreadPage>>()
    var navRefreshes = 0
    val syncs = mutableListOf<Long?>()

    private val pager = ThreadPager { query, search, cursor, limit ->
        pageRequests += query to cursor
        searches += search
        pageFailure?.let { throw it }
        if (cursor != null && cursor == failAt) throw DamailException.Network(java.io.IOException("offline"))
        val page = answer?.invoke(search, cursor, limit) ?: pages[cursor] ?: ThreadPage()
        pageDelivery?.await()
        page
    }

    private suspend fun answerAction() {
        actionDelivery?.await()
        batchFailure?.let { throw it }
    }

    override suspend fun cachedPage(query: ThreadQuery): ThreadPage? =
        cached ?: cachedWrites.lastOrNull { remembers && it.first.cacheKey == query.cacheKey }?.second

    override suspend fun page(query: ThreadQuery, cursor: String?): SortedPage = pager.page(query, cursor)

    override suspend fun cachePage(query: ThreadQuery, page: ThreadPage) {
        cachedWrites += query to page
    }

    override suspend fun batch(threadIds: List<String>, action: ThreadAction) {
        batches += threadIds to action
        answerAction()
    }

    override suspend fun junk(threadIds: List<String>) {
        junked += threadIds
        answerAction()
    }

    override suspend fun move(threadIds: List<String>, folderId: Long, within: String?) {
        moves += threadIds to folderId
        answerAction()
    }

    override suspend fun markRead(query: ThreadQuery): Int {
        markReads += query
        return markReadCount
    }

    override suspend fun refreshNav(minAgeMillis: Long) {
        navRefreshes++
    }

    override suspend fun sync(accountId: Long?) {
        syncs += accountId
    }
}

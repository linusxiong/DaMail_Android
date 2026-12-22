package app.damail.android.feature.mail.data

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MarkReadRequest
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.SemanticSearchRequest
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.model.ThreadAction
import app.damail.android.core.model.ThreadBatchRequest
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.MailActionsApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.apiCall
import app.damail.android.feature.mail.list.ThreadSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** Page size of every thread list (docs/spec/performance.md). */
const val PAGE_SIZE = 50

/**
 * Mail lists, shared navigation data, batch actions and AI search. Reads follow ADR 0004: cached
 * first page first, then the network, written back to the cache. All network calls go through
 * [apiCall]; cache and JSON work stays off the main thread.
 */
class MailRepository(
    private val api: MailApi,
    private val actions: MailActionsApi,
    private val cache: JsonCache,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) : ThreadSource {
    private val _nav = MutableStateFlow(MailNav())

    /** Shared by every mail screen. Starts empty; [loadCachedNav] and [refreshNav] fill it. */
    val nav: StateFlow<MailNav> = _nav.asStateFlow()

    private val navMutex = Mutex()
    private var cachedNavLoaded = false
    private var lastNavRefresh = 0L

    // ---- navigation data ----

    suspend fun loadCachedNav() {
        navMutex.withLock {
            if (cachedNavLoaded) return@withLock
            cachedNavLoaded = true
            withContext(io) {
                applyNav(
                    accounts = cache.get(KEY_ACCOUNTS, ACCOUNTS),
                    folders = cache.get(KEY_FOLDERS, FOLDERS),
                    labels = cache.get(KEY_LABELS, LABELS),
                    categories = cache.get(KEY_CATEGORIES, CATEGORIES),
                    stats = cache.get(KEY_STATS, MailStats.serializer()),
                )
            }
        }
    }

    override suspend fun refreshNav(minAgeMillis: Long) {
        navMutex.withLock {
            if (minAgeMillis > 0 && clock() - lastNavRefresh < minAgeMillis) return@withLock
            reloadNav()
        }
    }

    private suspend fun reloadNav() {
        // The parts are independent: one failing (or an older server without categories) must not hide the rest.
        val (accounts, folders, labels, categories, stats) =
            coroutineScope {
                val a = async { attempt { api.accounts() } }
                val f = async { attempt { api.folders() } }
                val l = async { attempt { api.labels() } }
                val c = async { attempt { api.categories() } }
                val s = async { attempt { api.stats() } }
                NavParts(a.await(), f.await(), l.await(), c.await(), s.await())
            }
        lastNavRefresh = clock()
        cachedNavLoaded = true // fresher than anything the cache holds
        withContext(io) {
            accounts?.let { cache.put(KEY_ACCOUNTS, it, ACCOUNTS) }
            folders?.let { cache.put(KEY_FOLDERS, it, FOLDERS) }
            labels?.let { cache.put(KEY_LABELS, it, LABELS) }
            categories?.let { cache.put(KEY_CATEGORIES, it, CATEGORIES) }
            stats?.let { cache.put(KEY_STATS, it, MailStats.serializer()) }
        }
        applyNav(accounts, folders, labels, categories, stats)
    }

    private data class NavParts(
        val accounts: List<AccountSummary>?,
        val folders: List<Folder>?,
        val labels: List<Label>?,
        val categories: List<MailCategory>?,
        val stats: MailStats?,
    )

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        apiCall(block)
    } catch (_: DamailException) {
        null
    }

    private fun applyNav(
        accounts: List<AccountSummary>?,
        folders: List<Folder>?,
        labels: List<Label>?,
        categories: List<MailCategory>?,
        stats: MailStats?,
    ) {
        _nav.update { old ->
            val a = accounts?.takeIf { it != old.accounts } ?: old.accounts
            val f = folders?.takeIf { it != old.folders } ?: old.folders
            val l = labels?.takeIf { it != old.labels } ?: old.labels
            val c = categories?.takeIf { it != old.categories } ?: old.categories
            val s = stats?.takeIf { it != old.stats } ?: old.stats
            val anyData = accounts != null || folders != null || labels != null || categories != null || stats != null
            if (a === old.accounts && f === old.folders && l === old.labels && c === old.categories && s === old.stats &&
                (old.ready || !anyData)
            ) {
                old
            } else {
                MailNav(a, f, l, c, s, ready = old.ready || anyData)
            }
        }
    }

    // ---- thread lists ----

    override suspend fun cachedPage(query: ThreadQuery): ThreadPage? = withContext(io) {
        cache.get(query.cacheKey, ThreadPage.serializer())
    }

    override suspend fun page(query: ThreadQuery, cursor: String?): ThreadPage {
        val page =
            apiCall {
                api.threads(
                    view = query.view,
                    accountId = query.accountId,
                    folderId = query.folderId,
                    query = query.q,
                    cursor = cursor,
                    limit = PAGE_SIZE,
                )
            }
        // A stripped list caches what is left of several pages; its controller does that.
        if (cursor == null && query.without.isEmpty()) cachePage(query, page)
        return page
    }

    override suspend fun cachePage(query: ThreadQuery, page: ThreadPage) {
        withContext(io) { cache.put(query.cacheKey, page, ThreadPage.serializer()) }
    }

    // ---- actions ----

    override suspend fun batch(threadIds: List<String>, action: ThreadAction) {
        if (threadIds.isEmpty()) return
        apiCall { actions.threadsBatch(ThreadBatchRequest(threadIds, action)) }
    }

    override suspend fun junk(threadIds: List<String>) {
        if (threadIds.isEmpty()) return
        // The thread endpoint has no junk action; collect the messages of each thread and move them.
        val ids =
            coroutineScope {
                threadIds
                    .chunked(THREAD_PARALLELISM)
                    .flatMap { chunk -> chunk.map { id -> async { apiCall { api.thread(id) } } }.map { it.await() } }
            }.flatMap { thread -> thread.messages.filter { it.folderSpecialUse != MailNav.JUNK }.map { it.id } }
                .distinct()
        if (ids.isEmpty()) return
        apiCall { actions.messagesBatch(MessageBatchRequest(ids, "junk")) }
    }

    override suspend fun move(threadIds: List<String>, folderId: Long, within: String?) {
        if (threadIds.isEmpty()) return
        val target = _nav.value.folderById[folderId]
        val ids =
            coroutineScope {
                threadIds
                    .chunked(THREAD_PARALLELISM)
                    .flatMap { chunk -> chunk.map { id -> async { apiCall { api.thread(id) } } }.map { it.await() } }
            }.flatMap { it.messages }
                .filter { m ->
                    (target == null || m.accountId == target.accountId) &&
                        (if (within != null) m.folderSpecialUse == within else m.folderSpecialUse !in FoldersLeftAlone) &&
                        (target == null || m.folder != target.path)
                }.map { it.id }
                .distinct()
        if (ids.isEmpty()) return
        ids.chunked(BATCH_MAX).forEach { apiCall { actions.messagesBatch(MessageBatchRequest(it, "move", folderId)) } }
    }

    override suspend fun markRead(query: ThreadQuery): Int {
        if (query.without.isEmpty()) {
            return apiCall {
                actions.markRead(MarkReadRequest(view = query.view, account = query.accountId, folder = query.folderId, q = query.q))
            }.updated
        }
        // The endpoint cannot leave categories out: collect the unread threads that belong to the list and mark those.
        val ids = LinkedHashSet<String>()
        var cursor: String? = null
        for (i in 0 until MARK_READ_PAGES) {
            val page = unreadPage(query, cursor, MARK_READ_PAGE_SIZE)
            page.items.filter(query::accepts).forEach {
                ids += it.threadId
                ids += it.copyThreadIds
            }
            cursor = page.nextCursor ?: break
        }
        return ids.chunked(BATCH_MAX).sumOf { apiCall { actions.threadsBatch(ThreadBatchRequest(it, ThreadAction.Read)) }.updated }
    }

    private suspend fun unreadPage(query: ThreadQuery, cursor: String?, limit: Int): ThreadPage = apiCall {
        api.threads(
            view = query.view,
            accountId = query.accountId,
            folderId = query.folderId,
            query = if (query.q.orEmpty().contains(UNREAD_QUERY)) query.q else joinQuery(query.q, UNREAD_QUERY),
            cursor = cursor,
            limit = limit,
        )
    }

    override suspend fun hasUnread(query: ThreadQuery): Boolean =
        unreadPage(query, cursor = null, limit = if (query.without.isEmpty()) 1 else PAGE_SIZE).items.any(query::accepts)

    override suspend fun sync(accountId: Long?) {
        apiCall { if (accountId == null) actions.syncAll() else actions.syncAccount(accountId) }
    }

    // ---- AI search ----

    suspend fun semanticSearch(q: String): SemanticSearchResult = apiCall {
        actions.semanticSearch(SemanticSearchRequest(q, SEMANTIC_LIMIT))
    }

    // ---- recent searches (kept in the cache table, so signing out clears them) ----

    suspend fun searchHistory(): List<String> = withContext(io) {
        cache.get(KEY_HISTORY, ListSerializer(String.serializer())) ?: emptyList()
    }

    /** [q] is English syntax; the same search moves to the front. Returns the new list. */
    suspend fun pushHistory(q: String): List<String> = withContext(io) {
        val list = (
            listOf(q) + (cache.get(KEY_HISTORY, ListSerializer(String.serializer())) ?: emptyList()).filter {
                it != q
            }
            ).take(HISTORY_MAX)
        cache.put(KEY_HISTORY, list, ListSerializer(String.serializer()))
        list
    }

    /** Removes [q], or everything when null. Returns the new list. */
    suspend fun dropHistory(q: String?): List<String> = withContext(io) {
        val list = if (q ==
            null
        ) {
            emptyList()
        } else {
            (cache.get(KEY_HISTORY, ListSerializer(String.serializer())) ?: emptyList()).filter { it != q }
        }
        cache.put(KEY_HISTORY, list, ListSerializer(String.serializer()))
        list
    }

    private companion object {
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_FOLDERS = "folders"
        const val KEY_LABELS = "labels"
        const val KEY_CATEGORIES = "categories"
        const val KEY_STATS = "stats"
        const val KEY_HISTORY = "search:history"
        const val HISTORY_MAX = 8
        const val SEMANTIC_LIMIT = 20
        const val THREAD_PARALLELISM = 6

        /** Most threads or messages one batch request takes (zod schemas in the server's v1.ts). */
        const val BATCH_MAX = 500
        const val MARK_READ_PAGES = 50
        const val MARK_READ_PAGE_SIZE = 100
        val FoldersLeftAlone = setOf("\\Sent", "\\Drafts", MailNav.JUNK, MailNav.TRASH)
        val ACCOUNTS = ListSerializer(AccountSummary.serializer())
        val FOLDERS = ListSerializer(Folder.serializer())
        val LABELS = ListSerializer(Label.serializer())
        val CATEGORIES = ListSerializer(MailCategory.serializer())
    }
}

/** The one repository instance (ADR 0003: features register their singletons lazily). */
fun AppGraph.mailRepository(): MailRepository = singleton { MailRepository(it.network.service(), it.network.service(), it.cache) }

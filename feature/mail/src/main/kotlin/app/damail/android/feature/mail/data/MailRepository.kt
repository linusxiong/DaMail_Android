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
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.list.InboxTab
import app.damail.android.feature.mail.list.TAB_ALL
import app.damail.android.feature.mail.list.TAB_PRIMARY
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

    private val pager = ThreadPager { query, search, cursor, limit ->
        apiCall {
            api.threads(
                view = query.view,
                accountId = query.accountId,
                folderId = query.folderId,
                query = search,
                cursor = cursor,
                limit = limit,
            )
        }
    }

    override suspend fun page(query: ThreadQuery, cursor: String?): SortedPage {
        val page = pager.page(query, cursor)
        if (cursor == null && query.rules == null) cachePage(query, ThreadPage(page.items, page.nextCursor))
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
        // Without a search the endpoint would take the whole inbox.
        if (query.searches.isEmpty()) return 0
        if (query.rules == null) {
            val scope = MarkReadRequest(query.view, query.accountId, query.folderId, query.searches.single())
            return apiCall { actions.markRead(scope) }.updated
        }
        // The endpoint knows nothing of the tabs: collect the unread conversations the list shows and mark those.
        val ids = pager.unread(query)
        return ids.chunked(BATCH_MAX).sumOf { apiCall { actions.threadsBatch(ThreadBatchRequest(it, ThreadAction.Read)) }.updated }
    }

    /** Ids of those of the [tabs] over the inbox [filter] that hold unread mail; "All Mail" is not looked at. */
    suspend fun tabsWithUnread(filter: MailFilter, tabs: List<InboxTab>): Set<String> {
        val stats = _nav.value.stats

        // The counters cover all folders: they can only rule a tab out.
        fun mayHave(tab: InboxTab) = tab.own.let { own ->
            own != null &&
                (
                    own.categories.any { (stats?.categories?.get(it)?.unread ?: 0) > 0 } ||
                        own.labels.any { (stats?.labels?.get("$it")?.unread ?: 0) > 0 }
                    )
        }
        return pager.tabsWithUnread(
            primary = filter.toQuery(tab = tabs.first { it.id == TAB_PRIMARY }),
            rest = tabs.filter { it.id != TAB_PRIMARY && it.id != TAB_ALL && mayHave(it) }.associate { it.id to filter.toQuery(tab = it) },
            primaryId = TAB_PRIMARY,
        )
    }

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
        val FoldersLeftAlone = setOf("\\Sent", "\\Drafts", MailNav.JUNK, MailNav.TRASH)
        val ACCOUNTS = ListSerializer(AccountSummary.serializer())
        val FOLDERS = ListSerializer(Folder.serializer())
        val LABELS = ListSerializer(Label.serializer())
        val CATEGORIES = ListSerializer(MailCategory.serializer())
    }
}

/** The one repository instance (ADR 0003: features register their singletons lazily). */
fun AppGraph.mailRepository(): MailRepository = singleton { MailRepository(it.network.service(), it.network.service(), it.cache) }

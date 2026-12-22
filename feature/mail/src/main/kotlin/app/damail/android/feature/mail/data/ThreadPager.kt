package app.damail.android.feature.mail.data

import app.damail.android.core.model.ThreadPage
import app.damail.android.core.model.ThreadSummary
import app.damail.android.feature.mail.list.RowPosition
import app.damail.android.feature.mail.list.position
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** One page of a list: a stretch of it, from where the page before ended down to [end]. */
class SortedPage(
    /** Every row the server has for the stretch, newest first. */
    val items: List<ThreadSummary> = emptyList(),
    /** Conversations that do not belong to the list, though they may be among [items]: another tab shows them. */
    val elsewhere: Set<String> = emptySet(),
    val nextCursor: String? = null,
    val end: RowPosition? = items.lastOrNull()?.position,
) {
    /** What belongs to the list. */
    val rows: List<ThreadSummary> get() = if (elsewhere.isEmpty()) items else items.filter { it.threadId !in elsewhere }

    /** The same stretch without the conversations [ids]. */
    fun without(ids: Set<String>): SortedPage = if (ids.isEmpty()) this else SortedPage(items, elsewhere + ids, nextCursor, end)
}

/** One request for a list: [search] is one of the query's searches, or one that belongs to its rules. */
internal typealias FetchThreads = suspend (query: ThreadQuery, search: String?, cursor: String?, limit: Int) -> ThreadPage

/**
 * Reads the lists of an inbox split into tabs (ADR 0029), page by page: puts the searches of a tab into one order and tells
 * apart what belongs to which tab. Keeps nothing between two calls; the cursor of a page says where every search goes on.
 *
 * Two facts about the server decide how (docs/spec/api.md). A search is about single mails: a conversation comes with the date and
 * category of its newest mail **that matches**. The labels of a row are those of the whole conversation, also of mail
 * outside the inbox. So a label on a row does not say that the search for the label finds it; "Primary" asks before it leaves
 * a row to another tab, or the conversation would be in none.
 */
internal class ThreadPager(private val fetch: FetchThreads) {

    suspend fun page(query: ThreadQuery, cursor: String?): SortedPage {
        val checks = query.checks
        return when {
            query.searches.isEmpty() -> SortedPage()

            checks.isNotEmpty() -> checkedPage(query, checks, cursor)

            query.searches.size > 1 -> mergedPage(query, cursor)

            else -> fetch(query, query.searches.single(), cursor, PAGE_SIZE).let {
                SortedPage(it.items, query.foreign(it.items), it.nextCursor)
            }
        }
    }

    /** Several searches as one list. */
    private suspend fun mergedPage(query: ThreadQuery, cursor: String?): SortedPage {
        val from = Place.parse(cursor)
        val streams = query.searches.mapIndexed { i, search -> Stream(query, search, from.starts.getOrElse(i) { START }, PAGE_SIZE) }
        fun ThreadSummary.isNew() = from.position == null || position < from.position
        inParallel(streams) { while (!it.ended && it.rows.none { row -> row.isNew() }) it.readOn() }
        // A search that goes on may have more right below its last row: only down to there is it certain what comes next.
        val end = streams.filterNot { it.ended }.maxOfOrNull { it.rows.last().position }
        // The same conversation, or a copy of it in another mailbox, may match several searches: where its newest match is.
        val seen = HashSet<String>()
        val items =
            streams.flatMap { it.rows }.filter { it.isNew() && (end == null || it.position >= end) }.sortedByDescending { it.position }
                .filter { row -> row.ids.none { it in seen }.also { seen += row.ids } }
        return SortedPage(
            items = items,
            elsewhere = query.foreign(items),
            nextCursor = end?.let { Place(it, streams.map { stream -> stream.goesOnBelow(it) }).toString() },
            end = end ?: items.lastOrNull()?.position,
        )
    }

    /** A page of the inbox for "Primary", with a look at the searches of the labels on it. */
    private suspend fun checkedPage(query: ThreadQuery, checks: Map<Long, String>, cursor: String?): SortedPage {
        val from = Place.parse(cursor)
        val start = from.starts.firstOrNull() ?: START
        val page = fetch(query, query.searches.single(), start.takeIf { it != START }, PAGE_SIZE)
        val streams = checks.keys.sorted().mapIndexed { i, id ->
            id to
                check(query, checks.getValue(id), from.starts.getOrElse(i + 1) { START })
        }
        val elsewhere = sort(page.items, requireNotNull(query.rules), streams.toMap()).filterValues { it != null }.keys
        // The labelled mail of a conversation is never newer than the newest one, so its search goes on below this page too.
        val end = page.items.lastOrNull()?.position
        val next = page.nextCursor?.let { next ->
            Place(end, listOf(next) + streams.map { (_, stream) -> stream.goesOnBelow(end) }).toString()
        }
        return SortedPage(page.items, elsewhere, next, end)
    }

    /** The id of the tab that shows each of [rows] of an inbox, null for "Primary". [checks]: the searches of the claimed labels. */
    private suspend fun sort(rows: List<ThreadSummary>, rules: TabRules, checks: Map<Long, Stream>): Map<String, String?> {
        val open = HashMap<Long, MutableSet<String>>()
        val byLabel = HashMap<String, Set<Long>>()
        val tabs =
            rows.associateTo(LinkedHashMap()) { row ->
                val tab = rules.tabOf(row)
                // The category is the one of a mail that is in the inbox: the search for it finds the conversation.
                if (tab != null && row.insight?.category !in tab.categories) {
                    val labels = row.labels.mapNotNullTo(HashSet()) { label -> label.id.takeIf { it in tab.labels } }
                    byLabel[row.threadId] = labels
                    labels.forEach { open.getOrPut(it) { HashSet() } += row.threadId }
                }
                row.threadId to tab?.id
            }
        inParallel(open.keys) { checks[it]?.lookFor(open.getValue(it)) }
        byLabel.forEach { (id, labels) -> if (labels.none { checks[it]?.has(id) == true }) tabs[id] = null }
        return tabs
    }

    // ---- unread mail ----

    /** The conversations of the list, and their copies, that have unread mail. */
    suspend fun unread(query: ThreadQuery): Set<String> {
        val rules = query.rules
        if (rules != null && rules.own == null) return unreadOfPrimary(query, rules)
        val ids = LinkedHashSet<String>()
        query.searches.forEach { search ->
            // A label may be on some mails of a conversation and the unread one be another, as the rows show. Few enough to look through.
            val whole = search != null && search in rules?.labelSearches.orEmpty().values
            readAll(query, if (whole) search else search.unread()) { page ->
                page.filter { it.unread && query.accepts(it) }.forEach { ids += it.ids }
                true
            }
        }
        return ids
    }

    private suspend fun unreadOfPrimary(query: ThreadQuery, rules: TabRules): Set<String> {
        val ids = LinkedHashSet<String>()
        val search = query.searches.single()
        val checks = query.checks.mapValues { (_, label) -> check(query, label, START) }
        // The list goes by the newest mail of a conversation, which need not be an unread one: with several it has to be looked up.
        val unsure = HashSet<String>()
        readAll(query, search.unread()) { page ->
            val (single, several) = page.partition { it.messageCount <= 1 || search == search.unread() }
            val tabs = sort(single, rules, checks)
            single.filter { tabs[it.threadId] == null }.forEach { ids += it.ids }
            several.forEach { unsure += it.threadId }
            true
        }
        if (unsure.isNotEmpty()) {
            readAll(query, search) { page ->
                val rows = page.filter { unsure.remove(it.threadId) }
                val tabs = sort(rows, rules, checks)
                rows.filter { tabs[it.threadId] == null }.forEach { ids += it.ids }
                unsure.isNotEmpty()
            }
        }
        return ids
    }

    /** Page after page, until [onPage] wants no more. */
    private suspend fun readAll(query: ThreadQuery, search: String?, onPage: suspend (List<ThreadSummary>) -> Boolean) {
        var cursor: String? = null
        repeat(MAX_PAGES) {
            val page = fetch(query, search, cursor, BIG_PAGE)
            if (!onPage(page.items)) return
            cursor = page.nextCursor ?: return
        }
    }

    /**
     * Ids of the tabs with unread mail. One look at the newest unread mail of the inbox answers it for most of them; the others in
     * [rest] are asked one by one, if there is more. [primary] and [rest] as for the plain list, not its unread mail only.
     */
    suspend fun tabsWithUnread(primary: ThreadQuery, rest: Map<String, ThreadQuery>, primaryId: String): Set<String> {
        val page = fetch(primary, primary.searches.single().unread(), null, BIG_PAGE)
        val checks = primary.checks.mapValues { (_, search) -> check(primary, search, START) }
        val tabs = primary.rules?.let { sort(page.items, it, checks) } ?: page.items.associate { it.threadId to null }
        val found = tabs.values.mapTo(HashSet()) { it ?: primaryId }
        if (page.nextCursor == null) return found
        val more = rest.filterKeys { it !in found }
        inParallel(more.keys) { id ->
            val query = more.getValue(id)
            val limit = if (query.rules == null) 1 else PAGE_SIZE
            if (query.searches.any { search -> fetch(query, search.unread(), null, limit).items.any(query::accepts) }) found += id
        }
        return found
    }

    // ---- searches ----

    /** One search, read from [start] on as far as it is needed. */
    private inner class Stream(private val query: ThreadQuery, private val search: String?, start: String, private val limit: Int) {
        private val pages = ArrayList<Pair<String, List<ThreadSummary>>>()
        private val found = HashSet<String>()
        private var next = start

        val ended get() = next == END
        val rows get() = pages.flatMap { it.second }

        fun has(threadId: String) = threadId in found

        suspend fun readOn() {
            val page = fetch(query, search, next.takeIf { it != START }, limit)
            pages += next to page.items
            page.items.forEach { found += it.ids }
            next = page.nextCursor ?: END
        }

        suspend fun lookFor(ids: Set<String>) {
            var reads = 0
            while (!ended && reads < MAX_CHECK_PAGES && !found.containsAll(ids)) {
                readOn()
                reads++
            }
        }

        /** The cursor that leads to what is older than [place]. The page [place] is on has to be read again: only pages have cursors. */
        fun goesOnBelow(place: RowPosition?): String =
            pages.firstOrNull { (_, rows) -> place != null && rows.isNotEmpty() && rows.last().position < place }?.first ?: next
    }

    private fun check(query: ThreadQuery, search: String, start: String) = Stream(query, search, start, BIG_PAGE)

    /** Where a list of several searches goes on: below [position], every search with its page of [starts]. */
    private class Place(val position: RowPosition?, val starts: List<String>) {
        override fun toString() = Json.encodeToString(Texts, listOf(position?.date.orEmpty(), "${position?.id ?: 0}") + starts)

        companion object {
            private val Texts = ListSerializer(String.serializer())

            /** The beginning for null, and for anything that is not one of these. */
            fun parse(cursor: String?): Place {
                val parts = cursor?.let { runCatching { Json.decodeFromString(Texts, it) }.getOrNull() }.orEmpty()
                if (parts.size < 2) return Place(null, emptyList())
                return Place(RowPosition(parts[0], parts[1].toLongOrNull() ?: 0).takeIf { it.date.isNotEmpty() }, parts.drop(2))
            }
        }
    }

    private companion object {
        /** In place of a cursor: the first page, and nothing left to read. */
        const val START = ""
        const val END = "."

        /** The most rows the server gives at once. */
        const val BIG_PAGE = 100

        /** How far a label is followed for conversations that may not have it in the inbox; what is not found stays in "Primary". */
        const val MAX_CHECK_PAGES = 5
        const val MAX_PAGES = 50
    }
}

/** The labels "Primary" has to look into before it leaves a row to their tab. */
private val ThreadQuery.checks: Map<Long, String> get() = rules?.takeIf { it.own == null }?.labelSearches.orEmpty()

private fun ThreadQuery.foreign(items: List<ThreadSummary>): Set<String> =
    if (rules == null) emptySet() else items.filterNot(::accepts).mapTo(HashSet()) { it.threadId }

/** The conversation and its copies in other mailboxes. */
private val ThreadSummary.ids: List<String> get() = if (copyThreadIds.isEmpty()) listOf(threadId) else listOf(threadId) + copyThreadIds

private fun String?.unread(): String? = if (orEmpty().contains(UNREAD_QUERY)) this else joinQuery(this, UNREAD_QUERY)

private suspend fun <T> inParallel(items: Collection<T>, block: suspend (T) -> Unit) = coroutineScope {
    items.map { async { block(it) } }.awaitAll()
    Unit
}

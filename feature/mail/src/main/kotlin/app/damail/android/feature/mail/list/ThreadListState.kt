package app.damail.android.feature.mail.list

import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.SortedPage
import app.damail.android.feature.mail.data.ThreadQuery
import app.damail.android.feature.mail.data.toQuery

enum class ListPhase {
    /** Nothing to show yet (no cache, request in flight). */
    Loading,
    Ready,

    /** The first request failed and there is nothing cached. */
    Failed,
}

/** Place of a row in the list: newest first by (lastDate, latestMessageId), as on the server. */
data class RowPosition(val date: String, val id: Long) : Comparable<RowPosition> {
    /** Smaller is older. */
    override fun compareTo(other: RowPosition): Int = compareValuesBy(this, other, { it.date }, { it.id })
}

internal val ThreadSummary.position: RowPosition get() = RowPosition(lastDate, latestMessageId)

/** One thread list: rows, paging, refresh and multi-select. Only ever replaced by new instances on real change. */
data class ThreadListState(
    val filter: MailFilter,
    val unreadOnly: Boolean = false,
    /** Which part of an inbox this is; [InboxTab.All] for every other list. */
    val tab: InboxTab = InboxTab.All,
    val items: List<ThreadSummary> = emptyList(),
    val nextCursor: String? = null,
    /**
     * Where the pages read from the server so far end ([nextCursor] continues there). Rows older than this are left over
     * from the cache and are confirmed or replaced as their page arrives. Null: nothing has been read yet.
     */
    val readTo: RowPosition? = null,
    val phase: ListPhase = ListPhase.Loading,
    /** The device has been asked for a copy. Until then, a few milliseconds, a list without rows is not worth a spinner. */
    val lookedUp: Boolean = false,
    /** The first request has been answered (or failed), so [nextCursor] is worth following. */
    val settled: Boolean = false,
    /** A pull-to-refresh is running (drives the indicator). */
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    /** The last "load more" failed; no automatic retry until the user taps retry. */
    val loadMoreFailed: Boolean = false,
    /** Several pages in a row held nothing for this tab: more is read when the user scrolls on, not by itself. */
    val paused: Boolean = false,
    val error: Throwable? = null,
    val selected: Set<String> = emptySet(),
    /** Multi-select was entered; it stays on with nothing selected until it is left. */
    val selectMode: Boolean = false,
) {
    val selecting: Boolean get() = selectMode || selected.isNotEmpty()

    /** Reaching the end of the rows should fetch the next page. */
    val loadsMoreByItself: Boolean
        get() = phase == ListPhase.Ready && settled && nextCursor != null && !loadingMore && !loadMoreFailed && !paused

    internal val query: ThreadQuery get() = filter.toQuery(unreadOnly, tab)

    /** Tells the lists of one mailbox apart. */
    internal val key: Pair<InboxTab, Boolean> get() = tab to unreadOnly
}

/** [items] with [rows] as they were before they were changed to [changed]; what has come from the server since then stands. */
internal fun undo(items: List<ThreadSummary>, rows: List<ThreadSummary>, changed: List<ThreadSummary>): List<ThreadSummary> {
    val old = rows.associateBy { it.threadId }
    val wrong = changed.associateBy { it.threadId }
    val result = items.mapTo(ArrayList()) { row -> old[row.threadId]?.takeIf { wrong[row.threadId] == row } ?: row }
    val here = items.mapTo(HashSet()) { it.threadId }
    rows.filter { it.threadId !in here && it.threadId !in wrong }.forEach { row ->
        val at = result.indexOfFirst { it.position < row.position }
        result.add(if (at < 0) result.size else at, row)
    }
    return result
}

/**
 * Installs one page from the server: the list's [first], or the one that continues at [ThreadListState.readTo]. The page
 * is the truth for the stretch it covers (from there to its [SortedPage.end], other tabs' rows included),
 * so rows in that stretch that it does not have are gone. Rows further down stay, rows equal to what was there keep
 * their instance (unchanged rows do not recompose), and the selection loses rows that are gone.
 */
internal fun mergePage(cur: ThreadListState, page: SortedPage, first: Boolean): ThreadListState {
    val old = cur.items
    val end = page.end
    val above =
        when {
            first -> emptyList()
            cur.readTo == null -> old
            else -> old.filter { it.position >= cur.readTo }
        }
    val seen = above.mapTo(HashSet()) { it.threadId }
    val oldById = old.associateBy { it.threadId }
    val fresh =
        page.rows.filter { seen.add(it.threadId) }.map { f -> oldById[f.threadId]?.takeIf { it == f } ?: f }
    // A row the page has and the tab does not want may still sit further down under its previous date.
    page.items.forEach { seen += it.threadId }
    val below =
        if (page.nextCursor == null || end == null) emptyList() else old.filter { it.threadId !in seen && it.position < end }
    val items = if (above.isEmpty() && below.isEmpty()) fresh else above + fresh + below
    // The first page read again: what was read below it still stands, and so does the place to continue.
    val keepsPlace = first && page.nextCursor != null && end != null && cur.readTo != null && cur.readTo < end
    val selected =
        if (cur.selected.isEmpty()) {
            cur.selected
        } else {
            val ids = items.mapTo(HashSet()) { it.threadId }
            cur.selected.filterTo(HashSet()) { it in ids }.let { kept -> if (kept.size == cur.selected.size) cur.selected else kept }
        }
    return cur.copy(
        items = if (items == old) old else items,
        nextCursor = if (keepsPlace) cur.nextCursor else page.nextCursor,
        readTo = if (keepsPlace) cur.readTo else end ?: cur.readTo,
        phase = ListPhase.Ready,
        settled = true,
        error = null,
        loadMoreFailed = false,
        selected = selected,
    )
}

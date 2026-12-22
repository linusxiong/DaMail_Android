package app.damail.android.feature.people.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.ContactRow
import app.damail.android.feature.people.common.keepWhileLoading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContactsUiState(
    val query: ContactQuery = ContactQuery(),
    /** Null until the cache or the network answered. */
    val contacts: List<ContactRow>? = null,
    val total: Int = 0,
    /** What [contacts] are the answer to; behind [query] for a moment while the next list loads. */
    val shown: ContactQuery = query,
    val refreshing: Boolean = true,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    /** Ignore-list entries (addresses and `@domains`), to tell why a contact is ignored. */
    val ignorePatterns: Set<String> = emptySet(),
    /** A change (nickname, ignore) is being saved. */
    val busy: Boolean = false,
) {
    val loading: Boolean get() = contacts == null && error == null
    val hasMore: Boolean get() = contacts != null && contacts.size < total
}

/** One-off results of a change, shown once as a message. */
sealed interface ContactsEvent {
    data class Failed(val error: Throwable) : ContactsEvent

    /** [removedInsights] existing AI analyses of the sender were deleted by the server. */
    data class Ignored(val pattern: String, val removedInsights: Int) : ContactsEvent

    data class Unignored(val pattern: String) : ContactsEvent
}

@OptIn(FlowPreview::class)
class ContactsViewModel(
    private val repository: ContactsRepository,
    searchDebounceMillis: Long = 300,
    private val pageSize: Int = ContactsRepository.PAGE_SIZE,
) : ViewModel() {
    private data class Core(
        val query: ContactQuery = ContactQuery(),
        /** The first page of [query] has arrived; before that the cache (default query only) stands in. */
        val loaded: Boolean = false,
        val items: List<ContactRow> = emptyList(),
        val total: Int = 0,
        val refreshing: Boolean = true,
        val loadingMore: Boolean = false,
        val error: Throwable? = null,
        val patterns: Set<String> = emptySet(),
        val busy: Boolean = false,
    )

    private val core = MutableStateFlow(Core())
    private val typed = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val eventChannel = Channel<ContactsEvent>(Channel.BUFFERED)
    private var loadJob: Job? = null

    /** Counts changes to the ignore list made here; main thread only. */
    private var patternChanges = 0

    val events: Flow<ContactsEvent> = eventChannel.receiveAsFlow()

    val state: StateFlow<ContactsUiState> =
        combine(core, repository.observeFirstPage()) { c, cached ->
            // Until the first page arrives, the cached default list stands in.
            val stand = cached?.takeIf { !c.loaded && c.query.isDefault }
            ContactsUiState(
                query = c.query,
                contacts = if (c.loaded) c.items else stand?.items,
                total = if (c.loaded) c.total else stand?.total ?: 0,
                refreshing = c.refreshing,
                loadingMore = c.loadingMore,
                error = c.error,
                ignorePatterns = c.patterns,
                busy = c.busy,
            )
        }.keepWhileLoading(
            isLoading = { it.loading },
            keep = { state, before -> state.copy(contacts = before.contacts, total = before.total, shown = before.shown) },
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContactsUiState())

    init {
        startLoad(ContactQuery())
        viewModelScope.launch { refreshPatterns() }
        viewModelScope.launch { typed.debounce(searchDebounceMillis).collect { text -> setQuery(core.value.query.copy(text = text)) } }
    }

    /** Called on every keystroke; the search runs once typing pauses. */
    fun search(text: String) {
        typed.tryEmit(text)
    }

    /** Switches order and the "not analyzed" filter in one step (one request). */
    fun select(sort: ContactSort, ignoredOnly: Boolean) = setQuery(core.value.query.copy(sort = sort, ignoredOnly = ignoredOnly))

    private fun setQuery(query: ContactQuery) {
        if (query == core.value.query) return
        startLoad(query)
    }

    fun retry() = startLoad(core.value.query)

    /** Pull to refresh: the list stays on screen until the new first page arrives. */
    suspend fun refreshNow() {
        val query = core.value.query
        core.update { it.copy(refreshing = true, error = null) }
        fetchFirstPage(query)
        refreshPatterns()
    }

    fun loadMore() {
        val current = core.value
        if (!current.loaded || current.loadingMore || current.refreshing || current.items.size >= current.total) return
        core.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val page = repository.load(current.query, current.items.size, pageSize)
                core.update { s ->
                    if (s.query !=
                        current.query
                    ) {
                        s
                    } else {
                        s.copy(items = (s.items + page.items).distinctBy { it.address }, total = page.total, loadingMore = false)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                core.update { it.copy(loadingMore = false) }
                eventChannel.trySend(ContactsEvent.Failed(e))
            }
        }
    }

    /** Sets (or, when blank, removes) the nickname shown for [address]. */
    fun saveAlias(address: String, alias: String) = change {
        val result = repository.setAlias(address, alias)
        patch(address) { it.copy(alias = result.alias) }
    }

    /** Puts [address] on the ignore list, or takes it off (removing the broader `@domain` entry when that is what covers it). */
    fun setIgnored(address: String, ignored: Boolean) = change {
        if (ignored) {
            val result = repository.ignore(address)
            patternChanges++
            core.update { it.copy(patterns = it.patterns + result.pattern) }
            patch(address) { it.copy(ignored = true) }
            eventChannel.trySend(ContactsEvent.Ignored(result.pattern, result.removedInsights))
        } else {
            val pattern = matchedIgnorePattern(address, core.value.patterns) ?: address.lowercase()
            repository.unignore(pattern)
            patternChanges++
            core.update { it.copy(patterns = it.patterns - pattern) }
            if (pattern == address.lowercase()) {
                patch(address) { it.copy(ignored = false) }
            } else {
                // A whole domain was freed: many rows may change.
                fetchFirstPage(core.value.query)
            }
            eventChannel.trySend(ContactsEvent.Unignored(pattern))
        }
    }

    private fun change(block: suspend () -> Unit) {
        if (core.value.busy) return
        core.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                eventChannel.trySend(ContactsEvent.Failed(e))
            } finally {
                core.update { it.copy(busy = false) }
            }
        }
    }

    /** Changes one row; in the "not analyzed" list a contact that is no longer ignored leaves the list. */
    private fun patch(address: String, change: (ContactRow) -> ContactRow) {
        core.update { s ->
            val updated = s.items.map { if (it.address == address) change(it) else it }
            if (s.query.ignoredOnly) {
                val kept = updated.filter { it.ignored }
                s.copy(items = kept, total = (s.total - (updated.size - kept.size)).coerceAtLeast(kept.size))
            } else {
                s.copy(items = updated)
            }
        }
    }

    private fun startLoad(query: ContactQuery) {
        loadJob?.cancel()
        core.update {
            it.copy(query = query, loaded = false, items = emptyList(), total = 0, refreshing = true, loadingMore = false, error = null)
        }
        loadJob = viewModelScope.launch { fetchFirstPage(query) }
    }

    private suspend fun fetchFirstPage(query: ContactQuery) {
        try {
            val page = repository.load(query, 0, pageSize)
            core.update { s ->
                if (s.query != query) s else s.copy(loaded = true, items = page.items, total = page.total, refreshing = false, error = null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            core.update { s -> if (s.query != query) s else s.copy(refreshing = false, error = e) }
        }
    }

    private suspend fun refreshPatterns() {
        try {
            // A list requested before a change was made does not contain it and would undo it here: ask again.
            do {
                val asked = patternChanges
                val patterns = repository.ignoredSenders().map { it.pattern.lowercase() }.toSet()
                if (asked == patternChanges) core.update { it.copy(patterns = patterns) }
            } while (asked != patternChanges)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The list only explains why a contact is ignored; the contacts themselves already say whether they are.
        }
    }
}

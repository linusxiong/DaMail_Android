package app.damail.android.feature.mail.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.MailView
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.MailRepository
import app.damail.android.feature.mail.data.joinQuery
import app.damail.android.feature.mail.list.ListContext
import app.damail.android.feature.mail.list.ListEvent
import app.damail.android.feature.mail.list.RowAction
import app.damail.android.feature.mail.list.RowChanges
import app.damail.android.feature.mail.list.ThreadListController
import app.damail.android.feature.mail.list.ThreadListState
import app.damail.android.feature.mail.list.listContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State of the AI (semantic) search: it calls a model twice, so it only runs when asked. */
sealed interface AiState {
    data object Off : AiState

    data class Loading(val q: String) : AiState

    data class Done(val q: String, val result: SemanticSearchResult) : AiState

    data class Failed(val q: String, val error: Throwable) : AiState
}

data class SearchUiState(
    /** The list the search was opened from (view / mailbox / folder / fixed conditions); a query is added on top of it. */
    val home: MailFilter,
    /** Search all mail instead of [home]. */
    val everywhere: Boolean = false,
    /** Submitted query in English syntax; empty until the user searched. */
    val submitted: String = "",
    val ai: AiState = AiState.Off,
    /** Null until it has been read: suggestions shown before would keep their place, and push the recent searches out of sight. */
    val history: List<String>? = null,
    val list: ThreadListState,
    val nav: MailNav,
    val context: ListContext,
) {
    /** True once there is something to show instead of the suggestions. */
    val showResults: Boolean get() = ai !is AiState.Off || submitted.isNotEmpty()

    /** Whether [home] is narrower than all mail, so there is a scope to choose. */
    val canNarrow: Boolean get() = home.copy(title = null) != AllMail
}

private val AllMail = MailFilter(view = MailView.All)

/**
 * The query to run right away for a page opened on somebody's mail (contacts, reports, the address sheet of a message
 * pass `from:` or `to:` over all mail). Null for a list the user wants to search in: its conditions stay a scope.
 */
internal fun openingQuery(scope: MailFilter): String? {
    if (scope.copy(query = null, title = null) != AllMail) return null
    val tokens = tokenize(scope.query.orEmpty())
    return if (tokens.isNotEmpty() && tokens.all { it.key == "from" || it.key == "to" }) normalizeQuery(scope.query.orEmpty()) else null
}

class SearchViewModel(private val repo: MailRepository, initialScope: MailFilter) : ViewModel() {
    private data class Local(
        val home: MailFilter,
        val everywhere: Boolean = false,
        val submitted: String = "",
        val ai: AiState = AiState.Off,
        val history: List<String>? = null,
    )

    private val local =
        MutableStateFlow(openingQuery(initialScope)?.let { Local(AllMail, submitted = it) } ?: Local(initialScope))

    // Nothing to list before the first search, so the controller does not load on its own.
    private val controller = ThreadListController(repo, viewModelScope, local.value.home, autoLoad = false)
    private var aiJob: Job? = null

    val state: StateFlow<SearchUiState> =
        combine(controller.state, repo.nav, local) { list, nav, l -> build(list, nav, l) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                build(controller.state.value, repo.nav.value, local.value),
            )

    val events: Flow<ListEvent> = controller.events

    /** Everything that is done to results goes through here; some of it is asked first. */
    val changes = RowChanges(controller) { repo.nav.value }

    init {
        viewModelScope.launch {
            repo.loadCachedNav()
            repo.refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS)
        }
        viewModelScope.launch {
            val history = repo.searchHistory()
            local.update { it.copy(history = history) }
        }
        if (local.value.submitted.isNotEmpty()) runPlain()
    }

    private fun build(list: ThreadListState, nav: MailNav, l: Local) =
        SearchUiState(l.home, l.everywhere, l.submitted, l.ai, l.history, list, nav, listContext(list.filter, nav))

    /** Plain search. [raw] is what the user typed (either language); it is stored and sent as English syntax. */
    fun submit(raw: String) {
        val q = normalizeQuery(raw)
        aiJob?.cancel()
        if (q.isEmpty()) {
            clear()
            return
        }
        local.update { it.copy(submitted = q, ai = AiState.Off) }
        runPlain()
        viewModelScope.launch {
            val history = repo.pushHistory(q)
            local.update { it.copy(history = history) }
        }
    }

    private fun runPlain() {
        val l = local.value
        val scope = if (l.everywhere) AllMail else l.home
        controller.setFilter(scope.copy(query = joinQuery(scope.query, l.submitted)))
    }

    /** AI search: [raw] is a natural-language description, sent as typed. */
    fun submitAi(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        aiJob?.cancel()
        local.update { it.copy(ai = AiState.Loading(q)) }
        aiJob =
            viewModelScope.launch {
                val next =
                    try {
                        AiState.Done(q, repo.semanticSearch(q))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AiState.Failed(q, e)
                    }
                local.update { it.copy(ai = next) }
            }
    }

    fun retryAi() {
        val q = (local.value.ai as? AiState.Failed)?.q ?: return
        submitAi(q)
    }

    /** Leaves AI mode; shows the plain results again if there were any. */
    fun backToPlain() {
        aiJob?.cancel()
        local.update { it.copy(ai = AiState.Off) }
        if (local.value.submitted.isNotEmpty()) runPlain()
    }

    /** Back to the suggestions (empty query). */
    fun clear() {
        aiJob?.cancel()
        local.update { it.copy(submitted = "", ai = AiState.Off) }
    }

    /** Switches between all mail and the list the search was opened from; results on screen follow. */
    fun searchEverywhere(on: Boolean) {
        if (local.value.everywhere == on) return
        controller.clearSelection()
        local.update { it.copy(everywhere = on) }
        if (local.value.submitted.isNotEmpty() && local.value.ai is AiState.Off) runPlain()
    }

    fun removeHistory(q: String) {
        viewModelScope.launch {
            val history = repo.dropHistory(q)
            local.update { it.copy(history = history) }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            val history = repo.dropHistory(null)
            local.update { it.copy(history = history) }
        }
    }

    // ---- results list (same behavior as a mailbox list) ----

    fun refresh() = controller.refresh(userInitiated = true)

    fun retry() = controller.retry()

    fun loadMore() = controller.loadMore()

    fun retryLoadMore() = controller.retryLoadMore()

    fun toggleSelect(threadId: String) = controller.toggleSelect(threadId)

    fun selectAll() = controller.selectAll()

    fun clearSelection() = controller.clearSelection()

    fun act(action: RowAction, ids: Set<String>? = null) = changes.act(action, ids)

    /** Moves results ([ids], default: the selection) to a folder of their mailbox. */
    fun move(folderId: Long, ids: Set<String>? = null) = changes.move(folderId, ids)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val NAV_MIN_AGE_MILLIS = 10_000L
    }
}

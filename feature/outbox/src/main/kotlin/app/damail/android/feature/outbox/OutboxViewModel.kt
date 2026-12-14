package app.damail.android.feature.outbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.drafts.DraftRepository
import app.damail.android.core.model.LiveEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class OutboxUiState(
    /** False until the cache or the first answer from the server arrived. */
    val loaded: Boolean = false,
    val sections: List<OutboxSection> = emptyList(),
    val refreshing: Boolean = false,
    /** Why the list could not be loaded; only shown while there is nothing to show. */
    val error: Throwable? = null,
    /** Mails with an action in flight. */
    val busy: Set<Long> = emptySet(),
    /** The last action failed. */
    val actionError: Throwable? = null,
)

/**
 * Cache first (ADR 0004): the list the last visit saw is shown at once, the server's answer replaces it, and
 * `drafts.updated` events (an agent submitted something, a send finished) refresh it while the page is open.
 */
@OptIn(FlowPreview::class)
internal class OutboxViewModel(
    private val repo: DraftRepository,
    events: Flow<LiveEvent> = emptyFlow(),
    private val now: () -> Long = System::currentTimeMillis,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _state = MutableStateFlow(OutboxUiState())
    val state: StateFlow<OutboxUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repo.observeOutbox().map { list -> list?.let { OutboxGroups.group(it, now()) } }.flowOn(computeDispatcher).collect { sections ->
                if (sections != null) _state.update { it.copy(loaded = true, sections = sections) }
            }
        }
        viewModelScope.launch {
            events.filterIsInstance<LiveEvent.DraftsUpdated>().debounce(EVENT_DEBOUNCE_MS).collect { refresh(silent = true) }
        }
        refresh()
    }

    fun refresh(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(refreshing = true) }
            try {
                repo.refreshOutbox()
                _state.update { it.copy(loaded = true, error = null, refreshing = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loaded = true, error = e, refreshing = false) }
            }
        }
    }

    fun reject(id: Long, reason: String?) = act(id) { repo.reject(id, reason) }

    /** Undo a queued mail or cancel its schedule: it goes back to the drafts. */
    fun cancel(id: Long) = act(id) { repo.cancel(id) }

    /** Send a failed mail again. */
    fun retry(id: Long) = act(id) { repo.send(id) }

    fun delete(id: Long) = act(id) { repo.delete(id) }

    fun dismissError() = _state.update { it.copy(actionError = null) }

    private fun act(id: Long, block: suspend () -> Unit) {
        _state.update { it.copy(busy = it.busy + id, actionError = null) }
        viewModelScope.launch {
            var failure: Throwable? = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
            _state.update { it.copy(busy = it.busy - id, actionError = failure) }
            // The server also announces the change, but the list should be right even if the event is missed.
            refresh(silent = true)
        }
    }

    private companion object {
        const val EVENT_DEBOUNCE_MS = 300L
    }
}

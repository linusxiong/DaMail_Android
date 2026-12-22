package app.damail.android.feature.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConversationListUiState(
    /** Newest first; null while nothing is cached yet. */
    val conversations: List<AssistantConversationSummary>? = null,
    /** First load without a cache. */
    val loading: Boolean = true,
    /** The list could not be loaded and there is nothing cached to show instead. */
    val error: Throwable? = null,
    /** A rename or delete was refused; shown once, then [dismissActionError]. */
    val actionError: Throwable? = null,
)

/** The assistant tab: cache-first list of conversations with rename and delete. */
class ConversationListViewModel(private val gateway: AssistantGateway) : ViewModel() {
    private class Status(val error: Throwable? = null, val actionError: Throwable? = null)

    private val status = MutableStateFlow(Status())
    private val excerpts = mutableMapOf<Long, String>()

    val state: StateFlow<ConversationListUiState> =
        combine(gateway.observeConversations(), status) { cached, st ->
            ConversationListUiState(
                conversations = cached,
                loading = cached == null && st.error == null,
                error = st.error.takeIf { cached == null },
                actionError = st.actionError,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ConversationListUiState())

    private var refreshing: Job? = null

    /**
     * Refreshes from the server; a cached list stays visible if this fails. Conversations also change on the web and
     * the server sends no event for them, so the screen calls this whenever the tab comes to the front.
     * A refresh already on its way is not started twice.
     */
    fun refresh() {
        if (refreshing?.isActive == true) return
        refreshing = viewModelScope.launch { load() }
    }

    /** Pull to refresh: waits for the fetch (joining one already running) so the indicator stays until it is done. */
    suspend fun refreshNow() {
        refreshing?.takeIf { it.isActive }?.let { return it.join() }
        val job = viewModelScope.launch { load() }
        refreshing = job
        job.join()
    }

    private suspend fun load() {
        try {
            gateway.refreshConversations()
            status.update { Status(actionError = it.actionError) }
        } catch (e: DamailException) {
            status.update { Status(error = e, actionError = it.actionError) }
        }
    }

    fun rename(id: Long, title: String) = launchAction { gateway.rename(id, title.trim()) }

    fun delete(id: Long) = launchAction { gateway.delete(id) }

    /** What the list last showed for this conversation, so a row scrolled back into view has its text at once. */
    fun knownExcerpt(conversation: AssistantConversationSummary): String? = excerpts[conversation.id]

    /** The start of the conversation's last message; null when it cannot be loaded. */
    suspend fun excerpt(conversation: AssistantConversationSummary): String? =
        gateway.excerpt(conversation)?.also { excerpts[conversation.id] = it }

    fun dismissActionError() = status.update { Status(error = it.error) }

    private fun launchAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: DamailException) {
                status.update { Status(error = it.error, actionError = e) }
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

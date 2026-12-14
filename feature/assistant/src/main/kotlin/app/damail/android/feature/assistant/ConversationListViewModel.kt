package app.damail.android.feature.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.network.DamailException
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

    val state: StateFlow<ConversationListUiState> =
        combine(gateway.observeConversations(), status) { cached, st ->
            ConversationListUiState(
                conversations = cached,
                loading = cached == null && st.error == null,
                error = st.error.takeIf { cached == null },
                actionError = st.actionError,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ConversationListUiState())

    /** Refreshes from the server; a cached list stays visible if this fails. */
    fun refresh() {
        viewModelScope.launch {
            try {
                gateway.refreshConversations()
                status.update { Status(actionError = it.actionError) }
            } catch (e: DamailException) {
                status.update { Status(error = e, actionError = it.actionError) }
            }
        }
    }

    fun rename(id: Long, title: String) = launchAction { gateway.rename(id, title.trim()) }

    fun delete(id: Long) = launchAction { gateway.delete(id) }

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

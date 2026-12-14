package app.damail.android.feature.settings.mailboxes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.MailboxSource
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A one-shot message the screen shows once (toast) and then consumes. */
sealed interface MailboxNotice {
    data object SyncStarted : MailboxNotice

    data class Failed(val error: Throwable) : MailboxNotice
}

data class MailboxesUiState(
    val accounts: List<AccountSummary> = emptyList(),
    val loading: Boolean = true,
    /** Only set while there is nothing to show; with data on screen, failures are a [notice]. */
    val error: Throwable? = null,
    val syncing: Set<Long> = emptySet(),
    val syncingAll: Boolean = false,
    val notice: MailboxNotice? = null,
)

/**
 * Mailbox status list. Shows the cached accounts first, then the network result, and follows
 * `account.status` / new-mail events live (ADR 0007). Adding or editing mailboxes is web-only.
 */
@OptIn(FlowPreview::class)
class MailboxesViewModel(private val source: MailboxSource, events: Flow<LiveEvent>, reloadDebounceMillis: Long = 800) : ViewModel() {
    private val _state = MutableStateFlow(MailboxesUiState())
    val state: StateFlow<MailboxesUiState> = _state.asStateFlow()
    private val reloads = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init {
        viewModelScope.launch {
            source.cached().collect { cached ->
                if (cached != null) _state.update { it.copy(accounts = cached, loading = false) }
            }
        }
        viewModelScope.launch { load(silent = false) }
        viewModelScope.launch { events.collect(::onEvent) }
        viewModelScope.launch { reloads.debounce(reloadDebounceMillis).collect { load(silent = true) } }
    }

    fun retry() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch { load(silent = false) }
    }

    fun sync(accountId: Long) {
        if (accountId in _state.value.syncing) return
        _state.update { it.copy(syncing = it.syncing + accountId) }
        viewModelScope.launch {
            val failure = runCatchingDamail { source.syncAccount(accountId) }
            _state.update {
                it.copy(
                    syncing = it.syncing - accountId,
                    notice =
                    failure?.let(MailboxNotice::Failed) ?: MailboxNotice.SyncStarted,
                )
            }
        }
    }

    fun syncAll() {
        if (_state.value.syncingAll) return
        _state.update { it.copy(syncingAll = true) }
        viewModelScope.launch {
            val failure = runCatchingDamail { source.syncAll() }
            _state.update { it.copy(syncingAll = false, notice = failure?.let(MailboxNotice::Failed)) }
            if (failure == null) load(silent = true)
        }
    }

    fun consumeNotice() {
        _state.update { it.copy(notice = null) }
    }

    private suspend fun load(silent: Boolean) {
        try {
            val accounts = source.load()
            _state.update { it.copy(accounts = accounts, loading = false, error = null) }
        } catch (e: DamailException) {
            _state.update {
                when {
                    it.accounts.isEmpty() -> it.copy(loading = false, error = e)
                    silent -> it
                    else -> it.copy(loading = false, notice = MailboxNotice.Failed(e))
                }
            }
        }
    }

    private fun onEvent(event: LiveEvent) {
        when (event) {
            is LiveEvent.AccountStatusChanged -> {
                _state.update { state ->
                    val index = state.accounts.indexOfFirst { it.id == event.accountId }
                    if (index < 0) return@update state
                    val old = state.accounts[index]
                    val updated = old.copy(status = event.status, lastError = event.error)
                    if (updated == old) state else state.copy(accounts = state.accounts.toMutableList().also { it[index] = updated })
                }
                // lastSyncAt and counters change when a sync finishes.
                reloads.tryEmit(Unit)
            }

            is LiveEvent.NewMessages, is LiveEvent.MessagesUpdated -> reloads.tryEmit(Unit)

            else -> Unit
        }
    }

    private inline fun runCatchingDamail(block: () -> Unit): DamailException? = try {
        block()
        null
    } catch (e: DamailException) {
        e
    }
}

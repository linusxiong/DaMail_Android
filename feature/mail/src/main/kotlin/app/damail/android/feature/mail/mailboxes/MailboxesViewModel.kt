package app.damail.android.feature.mail.mailboxes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.model.LiveEvent
import app.damail.android.feature.mail.component.lastUpdated
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.MailRepository
import app.damail.android.feature.mail.list.ListEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the mailboxes page draws. [nav] keeps its identity until a counter or name really changes. */
data class MailboxesUiState(
    val nav: MailNav,
    /** Keys of the smart mailboxes switched off; null until the settings are read (nothing is listed before). */
    val hidden: Set<String>?,
    /** From a pull to refresh until a mailbox reports a new sync time, at most [MailboxesViewModel.SYNC_WAIT_MILLIS]. */
    val syncing: Boolean = false,
)

/** The mail tab: the shared navigation data (accounts, folders, labels, counters) and the hidden smart mailboxes. */
class MailboxesViewModel(private val repo: MailRepository, private val settings: SettingsStore, liveEvents: Flow<LiveEvent>) :
    ViewModel() {
    private val hidden = MutableStateFlow<Set<String>?>(null)
    private val syncing = MutableStateFlow(false)
    private val _events = Channel<ListEvent>(Channel.BUFFERED)
    val events: Flow<ListEvent> = _events.receiveAsFlow()

    val state: StateFlow<MailboxesUiState> =
        combine(repo.nav, hidden, syncing, ::MailboxesUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), MailboxesUiState(repo.nav.value, null))

    init {
        viewModelScope.launch {
            repo.loadCachedNav()
            repo.refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS)
        }
        viewModelScope.launch {
            hidden.compareAndSet(null, settings.settings.first().hiddenMailboxes)
            // Taps change the state at once; the store follows, so quick taps never start from an old set.
            hidden.filterNotNull().drop(1).collect { settings.setHiddenMailboxes(it) }
        }
        viewModelScope.launch {
            liveEvents.collectLatest {
                delay(LIVE_DEBOUNCE_MILLIS)
                // An open list refreshes the same counters a moment earlier: no second round of requests then.
                repo.refreshNav(minAgeMillis = LIVE_MIN_AGE_MILLIS)
            }
        }
    }

    /** The page came back (another page popped, the app resumed): the counters may have changed meanwhile. */
    fun onResume() {
        viewModelScope.launch { repo.refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS) }
    }

    fun setShown(key: String, shown: Boolean) = hidden.update { it?.let { set -> if (shown) set - key else set + key } }

    /** Asks the server to sync every mailbox. Returns once it has accepted; [MailboxesUiState.syncing] lasts longer. */
    suspend fun sync() {
        if (!syncing.compareAndSet(expect = false, update = true)) return
        val before = lastUpdated(repo.nav.value)
        try {
            repo.sync(null)
            repo.refreshNav()
        } catch (e: CancellationException) {
            syncing.value = false
            throw e
        } catch (e: Exception) {
            syncing.value = false
            _events.trySend(ListEvent.Failed(e))
            return
        }
        viewModelScope.launch {
            try {
                val done = withTimeoutOrNull(SYNC_WAIT_MILLIS) { repo.nav.first { lastUpdated(it) != before } }
                if (done == null) repo.refreshNav()
            } finally {
                syncing.value = false
            }
        }
    }

    companion object {
        /** The server reports the end of a sync as an event; without one (no live connection) the wait ends here. */
        const val SYNC_WAIT_MILLIS = 10_000L
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val NAV_MIN_AGE_MILLIS = 10_000L

        /** Longer than the list's own 700 ms, so an open list goes first. */
        private const val LIVE_DEBOUNCE_MILLIS = 1_200L
        private const val LIVE_MIN_AGE_MILLIS = 700L
    }
}

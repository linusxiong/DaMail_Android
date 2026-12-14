package app.damail.android.feature.home.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.OverviewData
import app.damail.android.feature.home.common.RefreshTracker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OverviewUiState(
    val username: String = "",
    val stats: MailStats? = null,
    val overview: OverviewData? = null,
    val refreshing: Boolean = true,
    val error: Throwable? = null,
) {
    val hasData: Boolean get() = stats != null || overview != null

    /** Mailboxes whose sync is failing (shown as one line with a way to fix it). */
    val brokenAccounts: List<String> get() = stats?.accounts.orEmpty().filter { it.status == AccountStatus.Error }.map { it.email }
}

/**
 * Overview tab. Shows the cache straight away and refreshes while the tab is visible: once on
 * appearing, then (debounced) when the server reports new or changed mail, follow-ups or drafts.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class OverviewViewModel(
    private val repository: OverviewRepository,
    username: Flow<String>,
    events: Flow<LiveEvent>,
    refreshDebounceMillis: Long = 1_000,
) : ViewModel() {
    private val tracker = RefreshTracker()

    private val triggers: Flow<Unit> =
        merge(
            flowOf(Unit),
            events.filter(::affectsOverview).debounce(refreshDebounceMillis).map { },
        )

    val state: StateFlow<OverviewUiState> =
        channelFlow {
            launch { triggers.collect { tracker.run(repository::refresh) } }
            combine(repository.stats, repository.overview, username, tracker.state) { stats, overview, name, refresh ->
                OverviewUiState(name, stats, overview, refresh.running, refresh.error)
            }.collect { send(it) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OverviewUiState())

    /** The retry button. */
    fun refresh() {
        viewModelScope.launch { tracker.run(repository::refresh) }
    }

    /** Pull to refresh: returns when the refresh is done. */
    suspend fun refreshNow() = tracker.run(repository::refresh)

    private fun affectsOverview(event: LiveEvent): Boolean = when (event) {
        is LiveEvent.NewMessages,
        is LiveEvent.MessagesUpdated,
        is LiveEvent.FollowUpsUpdated,
        is LiveEvent.DraftsUpdated,
        is LiveEvent.AccountStatusChanged,
        -> true

        LiveEvent.Ready -> false
    }
}

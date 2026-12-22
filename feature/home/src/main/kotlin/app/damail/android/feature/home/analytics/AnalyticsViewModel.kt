package app.damail.android.feature.home.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.Analytics
import app.damail.android.feature.home.common.RefreshTracker
import app.damail.android.feature.home.common.keepWhileLoading
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AnalyticsUiState(
    val days: Int = 30,
    /** Data of [days] (the range before it for a moment): the cached response at first, the fresh one when the refresh is done. */
    val analytics: Analytics? = null,
    val refreshing: Boolean = true,
    val error: Throwable? = null,
) {
    val loading: Boolean get() = analytics == null && error == null
}

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(private val repository: AnalyticsRepository, initialDays: Int = 30) : ViewModel() {
    private val days = MutableStateFlow(initialDays)
    private val tracker = RefreshTracker()
    private var refreshJob: Job? = null

    val state: StateFlow<AnalyticsUiState> =
        days
            .flatMapLatest { d ->
                combine(repository.observe(d), tracker.state) { analytics, refresh ->
                    AnalyticsUiState(d, analytics, refresh.running, refresh.error)
                }
            }.keepWhileLoading(isLoading = { it.loading }, keep = { state, before -> state.copy(analytics = before.analytics) })
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalyticsUiState(initialDays))

    init {
        startRefresh(initialDays)
    }

    fun selectRange(value: Int) {
        if (value == days.value) return
        tracker.reset()
        days.value = value
        startRefresh(value)
    }

    fun retry() {
        tracker.reset()
        startRefresh(days.value)
    }

    /** Pull to refresh: returns when done. */
    suspend fun refreshNow() {
        tracker.run { repository.refresh(days.value) }
    }

    /** A newer request replaces the running one: the user only cares about the range on screen. */
    private fun startRefresh(value: Int) {
        val previous = refreshJob
        refreshJob =
            viewModelScope.launch {
                previous?.cancelAndJoinQuietly()
                tracker.run { repository.refresh(value) }
            }
    }

    private suspend fun Job.cancelAndJoinQuietly() {
        cancel()
        join()
    }
}

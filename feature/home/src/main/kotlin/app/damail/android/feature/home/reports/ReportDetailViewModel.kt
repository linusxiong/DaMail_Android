package app.damail.android.feature.home.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.Report
import app.damail.android.feature.home.common.RefreshTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ReportDetailUiState(
    val report: Report? = null,
    val refreshing: Boolean = true,
    val error: Throwable? = null,
    val deleting: Boolean = false,
    /** Set when deleting failed; cleared by [ReportDetailViewModel.errorShown]. */
    val deleteError: Throwable? = null,
    /** The report was deleted: the screen should close. */
    val deleted: Boolean = false,
) {
    val loading: Boolean get() = report == null && error == null && !deleted
}

class ReportDetailViewModel(private val repository: ReportsRepository, private val id: Long) : ViewModel() {
    private val tracker = RefreshTracker()
    private val deletion = MutableStateFlow(Deletion())

    private data class Deletion(val running: Boolean = false, val error: Throwable? = null, val done: Boolean = false)

    val state: StateFlow<ReportDetailUiState> =
        combine(repository.observeReport(id), tracker.state, deletion) { report, refresh, deletion ->
            ReportDetailUiState(report, refresh.running, refresh.error, deletion.running, deletion.error, deletion.done)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportDetailUiState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { refreshNow() }
    }

    suspend fun refreshNow() {
        tracker.run { repository.refreshReport(id) }
    }

    fun delete() {
        if (deletion.value.running) return
        deletion.value = Deletion(running = true)
        viewModelScope.launch {
            deletion.value =
                try {
                    repository.delete(id)
                    Deletion(done = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Deletion(error = e)
                }
        }
    }

    fun errorShown() {
        deletion.value = deletion.value.copy(error = null)
    }
}

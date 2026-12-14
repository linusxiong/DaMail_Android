package app.damail.android.feature.home.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.ReportKind
import app.damail.android.core.model.ReportSummary
import app.damail.android.feature.home.common.RefreshTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** One-off outcome of generating a report that the screen reacts to once. */
sealed interface ReportsNotice {
    /** Generated: open it. */
    data class Generated(val id: Long) : ReportsNotice

    data class Failed(val error: Throwable) : ReportsNotice
}

data class ReportsUiState(
    /** Null shows both kinds. */
    val kind: ReportKind? = null,
    /** Reports of [kind], newest first; null until the cache or the network answered. */
    val reports: List<ReportSummary>? = null,
    val refreshing: Boolean = true,
    val error: Throwable? = null,
    val generating: Boolean = false,
    val notice: ReportsNotice? = null,
) {
    val loading: Boolean get() = reports == null && error == null
}

class ReportsViewModel(private val repository: ReportsRepository, private val today: () -> LocalDate = LocalDate::now) : ViewModel() {
    private val kind = MutableStateFlow<ReportKind?>(null)
    private val generating = MutableStateFlow(false)
    private val notice = MutableStateFlow<ReportsNotice?>(null)
    private val tracker = RefreshTracker()

    val state: StateFlow<ReportsUiState> =
        combine(kind, repository.observeList(), tracker.state, generating, notice) { kind, all, refresh, generating, notice ->
            ReportsUiState(kind, all?.filter { kind == null || it.kind == kind }, refresh.running, refresh.error, generating, notice)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportsUiState())

    init {
        refresh()
    }

    fun selectKind(value: ReportKind?) {
        kind.value = value
    }

    fun refresh() {
        viewModelScope.launch { refreshNow() }
    }

    suspend fun refreshNow() {
        tracker.run { repository.refreshList() }
    }

    /**
     * Generates the report of a period of [kind]: the one in progress when [current], otherwise the last full one.
     * The screen gets the new report's id through [ReportsUiState.notice] and opens it.
     */
    fun generate(kind: ReportKind, current: Boolean) {
        if (generating.value) return
        generating.value = true
        viewModelScope.launch {
            try {
                val report = repository.generate(kind, if (current) today().toString() else null)
                notice.value = ReportsNotice.Generated(report.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice.value = ReportsNotice.Failed(e)
            } finally {
                generating.update { false }
            }
        }
    }

    fun noticeShown() {
        notice.value = null
    }
}

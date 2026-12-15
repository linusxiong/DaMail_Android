package app.damail.android.feature.settings.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.crash.CrashReport
import app.damail.android.core.crash.CrashReporter
import app.damail.android.core.crash.SendPolicy
import app.damail.android.core.crash.UploadResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A one-shot message the screen shows as a toast. */
enum class Notice { Sent, Failed }

internal fun UploadResult.toNotice(): Notice = if (this is UploadResult.Sent) Notice.Sent else Notice.Failed

data class DiagnosticsUiState(
    /** Newest first. */
    val reports: List<CrashReport> = emptyList(),
    val policy: SendPolicy = SendPolicy.Ask,
    val notice: Notice? = null,
)

/**
 * The list of stored reports and the standing send choice. Uploads run in [appScope]: leaving the
 * page must not cancel one half way (the report would stay marked unsent).
 */
class DiagnosticsViewModel(private val reporter: CrashReporter, private val appScope: CoroutineScope) : ViewModel() {
    private val notice = MutableStateFlow<Notice?>(null)

    val state: StateFlow<DiagnosticsUiState> =
        combine(reporter.reports, reporter.policy, notice) { reports, policy, notice -> DiagnosticsUiState(reports, policy, notice) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT),
                DiagnosticsUiState(reporter.reports.value, reporter.policy.value),
            )

    init {
        viewModelScope.launch { reporter.refresh() }
    }

    fun setPolicy(policy: SendPolicy) {
        appScope.launch { reporter.setPolicy(policy) }
    }

    fun clear() {
        appScope.launch { reporter.clear() }
    }

    fun noticeShown() = notice.update { null }

    private companion object {
        const val STOP_TIMEOUT = 5_000L
    }
}

data class ReportUiState(
    /** Null while loading, and after the report was deleted. */
    val report: CrashReport? = null,
    /** The redacted text: what Send, Share, Copy and the GitHub link carry. */
    val text: String = "",
    val sending: Boolean = false,
    val notice: Notice? = null,
)

/** One report: its text and the actions on it. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModel(
    private val reporter: CrashReporter,
    private val id: String,
    private val appScope: CoroutineScope,
    compute: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val sending = MutableStateFlow(false)
    private val notice = MutableStateFlow<Notice?>(null)

    private val report = reporter.reports.map { list -> list.firstOrNull { it.id == id } }.distinctUntilChanged()

    // Redaction and formatting of a big trace are not main-thread work.
    private val text = report.mapLatest { it?.let(reporter::text).orEmpty() }.flowOn(compute)

    val state: StateFlow<ReportUiState> =
        combine(report, text, sending, notice) { report, text, sending, notice -> ReportUiState(report, text, sending, notice) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT),
                ReportUiState(report = reporter.reports.value.firstOrNull { it.id == id }),
            )

    init {
        viewModelScope.launch { reporter.refresh() }
    }

    fun send() {
        if (sending.value) return
        sending.value = true
        appScope.launch {
            val result = reporter.send(id)
            notice.value = result.toNotice()
            sending.value = false
        }
    }

    fun delete() {
        appScope.launch { reporter.delete(id) }
    }

    fun issueUrl(report: CrashReport): String = reporter.issueUrl(report)

    fun noticeShown() = notice.update { null }

    private companion object {
        const val STOP_TIMEOUT = 5_000L
    }
}

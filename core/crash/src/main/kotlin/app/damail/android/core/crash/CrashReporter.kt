package app.damail.android.core.crash

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Stored reports and the rule that decides whether one is sent: **nothing is uploaded without a
 * yes**. A new report waits (status [ReportStatus.New]) until the user answers the next-launch
 * prompt ([answerPrompt]), sends it by hand from the diagnostics page ([send]), or has chosen
 * [SendPolicy.Always] once before. [SendPolicy.Never] only keeps reports. A failed upload keeps the
 * report, so it can be retried.
 */
class CrashReporter(
    private val store: CrashStore,
    private val uploader: CrashUploader,
    private val prefs: CrashPreferences,
    private val ingest: ExitInfoIngest?,
    private val redactor: Redactor = Redactor.Default,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val debugLog: ((String) -> Unit)? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private val _reports = MutableStateFlow<List<CrashReport>>(emptyList())
    private val _policy = MutableStateFlow(SendPolicy.Ask)

    /** Stored reports, newest first. */
    val reports: StateFlow<List<CrashReport>> = _reports.asStateFlow()

    val policy: StateFlow<SendPolicy> = _policy.asStateFlow()

    /** The report the next-launch dialog is about: the newest undecided one, only while the policy is [SendPolicy.Ask]. */
    val prompt: Flow<CrashReport?> = combine(_reports, _policy) { reports, policy ->
        reports.firstOrNull { it.status == ReportStatus.New }.takeIf { policy == SendPolicy.Ask }
    }.distinctUntilChanged()

    /**
     * Run once per process start: turns native crashes and ANRs the system recorded into reports, loads
     * the stored ones, and applies a remembered choice ([SendPolicy.Always] uploads, [SendPolicy.Never] keeps).
     */
    suspend fun start() = lock.withLock {
        withContext(io) {
            _policy.value = prefs.policy
            val added = try {
                ingest?.run().orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            added.forEach { debugLog?.invoke(ReportText.format(it)) }
            _reports.value = store.list()
            when (_policy.value) {
                SendPolicy.Always -> _reports.value.filter {
                    it.status == ReportStatus.New
                }.forEach { upload(it, failedStatus = ReportStatus.New) }

                SendPolicy.Never -> _reports.value.filter {
                    it.status == ReportStatus.New
                }.forEach { update(it.copy(status = ReportStatus.Kept)) }

                SendPolicy.Ask -> Unit
            }
        }
    }

    /**
     * The user's answer to the next-launch prompt. Sends the prompted report when [send], keeps it
     * otherwise; [remember] turns the answer into the standing policy. Older undecided reports stay on
     * the device unsent. Returns null when [send] is false or nothing was waiting.
     */
    suspend fun answerPrompt(send: Boolean, remember: Boolean): UploadResult? = lock.withLock {
        withContext(io) {
            if (remember) setPolicyLocked(if (send) SendPolicy.Always else SendPolicy.Never)
            val waiting = _reports.value.filter { it.status == ReportStatus.New }
            val target = waiting.firstOrNull()
            // Only the newest was shown, so only it can be sent; the rest is decided as "keep".
            waiting.drop(1).forEach { update(it.copy(status = ReportStatus.Kept)) }
            if (target == null) return@withContext null
            // Decided right away, so the prompt closes while the upload runs.
            val decided = target.copy(status = ReportStatus.Kept)
            update(decided)
            if (send) upload(decided, failedStatus = ReportStatus.Kept) else null
        }
    }

    /** Sends one stored report because the user asked for exactly that (diagnostics page). */
    suspend fun send(id: String): UploadResult = lock.withLock {
        withContext(io) {
            val report = store.get(id) ?: return@withContext UploadResult.Failed(null, "missing")
            upload(report, failedStatus = ReportStatus.Kept)
        }
    }

    suspend fun setPolicy(policy: SendPolicy) = lock.withLock { withContext(io) { setPolicyLocked(policy) } }

    suspend fun delete(id: String) = lock.withLock {
        withContext(io) {
            store.delete(id)
            _reports.value = store.list()
        }
    }

    suspend fun clear() = lock.withLock {
        withContext(io) {
            store.clear()
            _reports.value = emptyList()
        }
    }

    suspend fun refresh() = lock.withLock { withContext(io) { _reports.value = store.list() } }

    /** The redacted text of [report]: exactly what [send], sharing and the GitHub link carry. */
    fun text(report: CrashReport): String = ReportText.format(report.redacted(redactor))

    fun issueUrl(report: CrashReport): String = IssueLink.url(report, redactor)

    private fun setPolicyLocked(policy: SendPolicy) {
        prefs.policy = policy
        _policy.value = policy
    }

    /**
     * Not cancellable: once the user agreed, the upload and the bookkeeping that follows it finish even
     * if the caller (a dialog that just closed) is gone, or the report would stay marked unsent.
     */
    private suspend fun upload(report: CrashReport, failedStatus: ReportStatus): UploadResult = withContext(NonCancellable) {
        val result = uploader.upload(report.redacted(redactor))
        when (result) {
            is UploadResult.Sent -> update(report.copy(status = ReportStatus.Sent, sentAtMillis = clock()))
            else -> update(report.copy(status = if (report.status == ReportStatus.Sent) ReportStatus.Sent else failedStatus))
        }
        result
    }

    private fun update(report: CrashReport) {
        store.save(report)
        _reports.value = store.list()
    }

    companion object {
        /** The real thing: files in `filesDir/crashes`, the system's exit history, the uploader for [CrashConfig.dsn]. */
        fun create(context: Context, config: CrashConfig): CrashReporter {
            val app = context.applicationContext
            val store = CrashStore(CrashHandler.directory(app))
            val prefs = SharedPrefsCrashPreferences(app)
            val redactor = Redactor.Default
            val builder = ReportBuilder(config, redactor, locale = { localeOf(app) })
            val ingest = ExitInfoIngest(
                source = ActivityManagerExitInfoSource(app),
                store = store,
                prefs = prefs,
                builder = builder,
                baseline = { runCatching { app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime }.getOrDefault(0L) },
            )
            return CrashReporter(
                store = store,
                uploader = EnvelopeUploader(Dsn.parse(config.dsn), config, redactor, log = if (config.debug) DebugLog::log else null),
                prefs = prefs,
                ingest = ingest,
                redactor = redactor,
                debugLog = if (config.debug) DebugLog::log else null,
            )
        }
    }
}

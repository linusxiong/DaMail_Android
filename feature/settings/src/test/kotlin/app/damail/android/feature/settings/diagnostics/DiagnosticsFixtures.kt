package app.damail.android.feature.settings.diagnostics

import app.damail.android.core.crash.AppInfo
import app.damail.android.core.crash.CrashKind
import app.damail.android.core.crash.CrashPreferences
import app.damail.android.core.crash.CrashReport
import app.damail.android.core.crash.CrashReporter
import app.damail.android.core.crash.CrashStore
import app.damail.android.core.crash.CrashUploader
import app.damail.android.core.crash.DeviceInfo
import app.damail.android.core.crash.ExceptionInfo
import app.damail.android.core.crash.Redactor
import app.damail.android.core.crash.ReportStatus
import app.damail.android.core.crash.SendPolicy
import app.damail.android.core.crash.StackFrame
import app.damail.android.core.crash.UploadResult
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files

/** Synthetic report: every host, address and token is made up. */
fun crashReport(
    id: String = "a".repeat(32),
    time: Long = 1_800_000_000_000L,
    kind: CrashKind = CrashKind.Jvm,
    status: ReportStatus = ReportStatus.New,
    type: String = "java.lang.IllegalStateException",
    message: String = "boom at https://mail.example.com/api/v1/threads for alice@example.com",
) = CrashReport(
    id = id,
    kind = kind,
    timeMillis = time,
    pid = 7,
    thread = "main",
    app = AppInfo("0.1.0", 7, "release"),
    device = DeviceInfo("Acme", "Phone 1", "arm64-v8a", "13", 33),
    locale = "en-US",
    exceptions = listOf(
        ExceptionInfo(type, message, listOf(StackFrame("app.damail.android.MainActivity", "onCreate", "MainActivity.kt", 21))),
    ),
    status = status,
)

class FakePrefs(override var policy: SendPolicy = SendPolicy.Ask, override var lastExitTimestamp: Long = 0L) : CrashPreferences

class FakeUploader(var result: (CrashReport) -> UploadResult = { UploadResult.Sent(it.id) }) : CrashUploader {
    val uploaded = ArrayList<CrashReport>()

    override suspend fun upload(report: CrashReport): UploadResult {
        uploaded += report
        return result(report)
    }
}

/** A real reporter on a temporary directory, with a fake uploader and in-memory preferences. */
class TestReporter(reports: List<CrashReport> = emptyList(), policy: SendPolicy = SendPolicy.Ask) {
    val dir: File = Files.createTempDirectory("diag-test").toFile().also { it.deleteOnExit() }
    val store = CrashStore(dir)
    val uploader = FakeUploader()
    val prefs = FakePrefs(policy)
    val reporter = CrashReporter(store, uploader, prefs, ingest = null, redactor = Redactor(), io = Dispatchers.Unconfined, clock = { 99L })

    init {
        reports.forEach(store::save)
    }
}

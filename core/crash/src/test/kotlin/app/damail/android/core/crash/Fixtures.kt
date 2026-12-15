package app.damail.android.core.crash

import java.io.File
import java.nio.file.Files

/** Synthetic values only: every host, address and token below is made up. */
val testConfig = CrashConfig(versionName = "0.1.0", versionCode = 7, debug = false, dsn = "https://0123456789abcdef@glitch.example.com/42")

val testDevice = DeviceInfo(manufacturer = "Acme", model = "Phone 1", abi = "arm64-v8a", release = "13", sdk = 33)

fun testBuilder(redactor: Redactor = Redactor()) = ReportBuilder(testConfig, redactor, device = { testDevice }, locale = { "zh-CN" })

fun report(
    id: String = "a".repeat(32),
    time: Long = 1_800_000_000_000L,
    kind: CrashKind = CrashKind.Jvm,
    status: ReportStatus = ReportStatus.New,
    pid: Int = 100,
    type: String = "java.lang.IllegalStateException",
    message: String? = "boom",
    frames: List<StackFrame> = listOf(
        StackFrame("app.damail.android.MainActivity", "onCreate", "MainActivity.kt", 21),
        StackFrame("android.app.Activity", "performCreate", "Activity.java", 8305),
    ),
    trace: String? = null,
) = CrashReport(
    id = id,
    kind = kind,
    timeMillis = time,
    pid = pid,
    thread = "main",
    app = AppInfo("0.1.0", 7, "release"),
    device = testDevice,
    locale = "zh-CN",
    exceptions = listOf(ExceptionInfo(type, message, frames)),
    trace = trace,
    status = status,
)

fun tempDir(): File = Files.createTempDirectory("crash-test").toFile().also { it.deleteOnExit() }

class FakePreferences(override var policy: SendPolicy = SendPolicy.Ask, override var lastExitTimestamp: Long = 0L) : CrashPreferences

class FakeUploader(var result: (CrashReport) -> UploadResult = { UploadResult.Sent(it.id) }) : CrashUploader {
    val uploaded = ArrayList<CrashReport>()

    override suspend fun upload(report: CrashReport): UploadResult {
        uploaded += report
        return result(report)
    }
}

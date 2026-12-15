package app.damail.android.core.crash

import kotlinx.serialization.Serializable

/** How the process died. */
@Serializable
enum class CrashKind { Jvm, Native, Anr }

/** What the user has decided about a stored report. */
@Serializable
enum class ReportStatus {
    /** Not shown to the user yet: waiting for the next-launch decision. */
    New,

    /** Decided (declined, or an upload failed): stays on the device, can still be sent or shared by hand. */
    Kept,

    /** Uploaded after the user agreed. */
    Sent,
}

@Serializable
data class AppInfo(val versionName: String, val versionCode: Long, val buildType: String)

@Serializable
data class DeviceInfo(val manufacturer: String, val model: String, val abi: String, val release: String, val sdk: Int)

/** One stack frame; [module] is the class (or the library for native frames), [function] the method. */
@Serializable
data class StackFrame(
    val module: String? = null,
    val function: String? = null,
    val file: String? = null,
    val line: Int = 0,
    val native: Boolean = false,
)

@Serializable
data class ExceptionInfo(val type: String, val message: String? = null, val frames: List<StackFrame> = emptyList())

/**
 * Everything one crash report holds. Strings are already redacted when a report is stored
 * ([Redactor]); the report is redacted again before anything leaves the app.
 *
 * [exceptions] is the cause chain, outermost (the thrown exception) first, as `printStackTrace`
 * lists it. Native crashes and ANRs have one synthetic entry; their full trace text is in [trace].
 */
@Serializable
data class CrashReport(
    /** 32 lowercase hex characters: also the event id on the server, so re-sending a report is idempotent. */
    val id: String,
    val kind: CrashKind,
    val timeMillis: Long,
    val pid: Int = 0,
    val thread: String? = null,
    val app: AppInfo,
    val device: DeviceInfo,
    val locale: String,
    val exceptions: List<ExceptionInfo> = emptyList(),
    val trace: String? = null,
    /** The system's one-line reason for native crashes and ANRs. */
    val exit: String? = null,
    val status: ReportStatus = ReportStatus.New,
    val sentAtMillis: Long? = null,
) {
    /** Short name for lists and issue titles: the thrown exception's class, the signal or `ANR`. */
    val title: String
        get() = when (kind) {
            CrashKind.Anr -> "ANR"
            else -> exceptions.firstOrNull()?.type?.substringAfterLast('.') ?: kind.name
        }
}

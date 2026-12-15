package app.damail.android.core.crash

import java.util.IdentityHashMap
import java.util.UUID

/**
 * Turns a throwable, or a system exit record, into a redacted [CrashReport]. No I/O, no coroutines:
 * the uncaught-exception handler calls it on the dying thread. Every part that can fail is guarded
 * by the caller; this class itself only avoids anything slow (caps on chain, frames and text).
 */
class ReportBuilder(
    private val config: CrashConfig,
    private val redactor: Redactor,
    private val device: () -> DeviceInfo = ::currentDevice,
    private val locale: () -> String = { "" },
) {
    private fun app() = AppInfo(config.versionName, config.versionCode, config.buildType)

    fun fromThrowable(
        thread: Thread?,
        error: Throwable,
        nowMillis: Long = System.currentTimeMillis(),
        pid: Int = android.os.Process.myPid(),
    ): CrashReport {
        val chain = ArrayList<ExceptionInfo>()
        val seen = IdentityHashMap<Throwable, Boolean>()
        var t: Throwable? = error
        while (t != null && seen.put(t, true) == null && chain.size < MAX_CHAIN) {
            chain += info(t)
            t = t.cause
        }
        return CrashReport(
            id = newId(),
            kind = CrashKind.Jvm,
            timeMillis = nowMillis,
            pid = pid,
            thread = thread?.name,
            app = app(),
            device = device(),
            locale = locale(),
            exceptions = chain,
        ).redacted(redactor)
    }

    /** A report for a process the system saw die (native crash, ANR, or a JVM crash our handler never recorded). */
    fun fromExit(record: ExitRecord): CrashReport? {
        val kind = when (record.reason) {
            ExitRecord.NATIVE -> CrashKind.Native
            ExitRecord.ANR -> CrashKind.Anr
            ExitRecord.CRASH -> CrashKind.Jvm
            else -> return null
        }
        val bytes = record.trace()
        val parsed = when (kind) {
            CrashKind.Native -> bytes?.let { NativeTombstone.parse(it) }
                ?: bytes?.takeIf { it.isNotEmpty() }?.let { TraceText.fromText(it) }

            CrashKind.Anr -> bytes?.let { TraceText.fromAnr(it) }

            CrashKind.Jvm -> null
        }
        val description = record.description?.takeIf { it.isNotBlank() }
        val type = when (kind) {
            CrashKind.Native -> parsed?.type ?: "NativeCrash"
            CrashKind.Anr -> "ApplicationNotResponding"
            CrashKind.Jvm -> "Crash"
        }
        val message = parsed?.message ?: description
        return CrashReport(
            id = newId(),
            kind = kind,
            timeMillis = record.timestamp,
            pid = record.pid,
            thread = parsed?.thread,
            app = app(),
            device = device(),
            locale = locale(),
            exceptions = listOf(ExceptionInfo(type = type, message = message, frames = parsed?.frames.orEmpty())),
            trace = parsed?.text,
            exit = listOfNotNull(description, "importance=${record.importance}").joinToString("; "),
        ).redacted(redactor)
    }

    private fun info(t: Throwable): ExceptionInfo {
        val message = try {
            t.message
        } catch (_: Throwable) {
            null
        }
        val frames = try {
            t.stackTrace.take(MAX_FRAMES).map {
                StackFrame(
                    module = it.className,
                    function = it.methodName,
                    file = it.fileName,
                    line = it.lineNumber,
                    native = it.isNativeMethod,
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
        return ExceptionInfo(type = t.javaClass.name, message = message?.take(MAX_MESSAGE), frames = frames)
    }

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "")

    companion object {
        const val MAX_CHAIN = 8
        const val MAX_FRAMES = 100
    }
}

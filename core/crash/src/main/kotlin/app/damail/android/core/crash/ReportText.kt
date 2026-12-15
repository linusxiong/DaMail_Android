package app.damail.android.core.crash

import java.time.Instant

/** The plain-text form of a report: what the user reads before sending, shares or pastes into an issue. */
object ReportText {
    /** The full report. Run [redacted] first when the report did not come straight out of the store. */
    fun format(report: CrashReport): String = buildString {
        append(header(report))
        append('\n')
        if (report.kind == CrashKind.Jvm) {
            report.exceptions.forEachIndexed { index, e ->
                if (index > 0) append("Caused by: ")
                append(e.type)
                if (!e.message.isNullOrEmpty()) append(": ").append(e.message)
                append('\n')
                e.frames.forEach { append("\tat ").append(frame(it)).append('\n') }
            }
        } else {
            report.exit?.let { append(it).append('\n') }
            report.trace?.let { append(it).append('\n') }
        }
    }.trimEnd() + "\n"

    /** The device and build lines every report starts with. */
    fun header(report: CrashReport): String = buildString {
        append("DaMail ").append(report.app.versionName).append(" (").append(report.app.versionCode).append(") ")
            .append(report.app.buildType).append('\n')
        append("Android ").append(report.device.release).append(" (API ").append(report.device.sdk).append(")\n")
        append("Device: ").append(report.device.manufacturer).append(' ').append(report.device.model)
            .append(" (").append(report.device.abi).append(")\n")
        append("Locale: ").append(report.locale).append('\n')
        append("Time: ").append(Instant.ofEpochMilli(report.timeMillis)).append('\n')
        append("Type: ").append(
            when (report.kind) {
                CrashKind.Jvm -> "crash"
                CrashKind.Native -> "native crash"
                CrashKind.Anr -> "ANR"
            },
        ).append('\n')
        report.thread?.let { append("Thread: ").append(it).append('\n') }
    }

    internal fun frame(f: StackFrame): String {
        val where = when {
            f.native && f.file == null -> "Native Method"
            f.file == null -> "Unknown Source"
            f.line > 0 -> "${f.file}:${f.line}"
            else -> f.file
        }
        val name = if (f.module != null && f.function != null) "${f.module}.${f.function}" else f.function ?: f.module ?: "?"
        return "$name($where)"
    }
}

/** A copy with every free-text and identifier field redacted. Idempotent. */
fun CrashReport.redacted(redactor: Redactor): CrashReport = copy(
    thread = redactor.code(thread),
    exceptions = exceptions.map { e ->
        e.copy(
            type = redactor.code(e.type).orEmpty(),
            message = redactor.text(e.message)?.take(MAX_MESSAGE),
            frames = e.frames.map { f ->
                f.copy(module = redactor.code(f.module), function = redactor.code(f.function), file = redactor.code(f.file))
            },
        )
    },
    trace = redactor.text(trace)?.take(MAX_TRACE),
    exit = redactor.text(exit)?.take(MAX_MESSAGE),
)

internal const val MAX_MESSAGE = 2_000
internal const val MAX_TRACE = 64_000

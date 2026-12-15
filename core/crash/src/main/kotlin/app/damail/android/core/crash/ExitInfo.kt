package app.damail.android.core.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import java.io.ByteArrayOutputStream

/** One process death the system recorded (`ApplicationExitInfo`), reduced to what reports need. */
class ExitRecord(
    val timestamp: Long,
    val pid: Int,
    val reason: Int,
    val description: String?,
    val importance: Int,
    /** The system's trace of the dying process, read on demand and capped; null when there is none. */
    val trace: () -> ByteArray?,
) {
    companion object {
        const val CRASH = ApplicationExitInfo.REASON_CRASH
        const val NATIVE = ApplicationExitInfo.REASON_CRASH_NATIVE
        const val ANR = ApplicationExitInfo.REASON_ANR
    }
}

fun interface ExitInfoSource {
    /** Recorded exits of this app, any order. */
    fun read(): List<ExitRecord>
}

/** The real source: `ActivityManager.getHistoricalProcessExitReasons` for this package. */
class ActivityManagerExitInfoSource(private val context: Context) : ExitInfoSource {
    override fun read(): List<ExitRecord> {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        val infos = try {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_RECORDS)
        } catch (_: RuntimeException) {
            return emptyList()
        }
        return infos.filter { it.reason == ExitRecord.CRASH || it.reason == ExitRecord.NATIVE || it.reason == ExitRecord.ANR }.map { info ->
            ExitRecord(
                timestamp = info.timestamp,
                pid = info.pid,
                reason = info.reason,
                description = info.description,
                importance = info.importance,
                trace = { readCapped(info) },
            )
        }
    }

    private fun readCapped(info: ApplicationExitInfo): ByteArray? = try {
        info.traceInputStream?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER)
            var left = MAX_TRACE_BYTES
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size, left))
                if (n < 0) break
                out.write(buffer, 0, n)
                left -= n
            }
            out.toByteArray()
        }
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val MAX_RECORDS = 16
        const val MAX_TRACE_BYTES = 1 shl 20
        const val BUFFER = 8192
    }
}

/**
 * Turns exits recorded since the last run into stored reports, once each. A `REASON_CRASH` the
 * uncaught-exception handler already wrote (same pid, nearly the same time) is skipped; native crashes
 * and ANRs never have such a twin because the JVM handler does not run for them.
 */
class ExitInfoIngest(
    private val source: ExitInfoSource,
    private val store: CrashStore,
    private val prefs: CrashPreferences,
    private val builder: ReportBuilder,
    /** Where to start when nothing was processed yet: exits older than this build's install are not ours. */
    private val baseline: () -> Long,
) {
    /** Reads, stores and returns the new reports; remembers the newest exit so it is not reported twice. */
    fun run(): List<CrashReport> {
        val since = prefs.lastExitTimestamp.takeIf { it > 0 } ?: baseline()
        val records = source.read().filter { it.timestamp > since }.sortedBy { it.timestamp }
        if (records.isEmpty()) return emptyList()
        val existing = store.list()
        val added = ArrayList<CrashReport>()
        for (record in records) {
            if (record.reason == ExitRecord.CRASH && existing.any { isSameCrash(it, record) }) continue
            val report = try {
                builder.fromExit(record)
            } catch (_: Exception) {
                null
            } ?: continue
            store.save(report)
            added += report
        }
        prefs.lastExitTimestamp = records.last().timestamp
        return added
    }

    companion object {
        /** The system records the death a moment after the handler wrote its file. */
        const val SAME_CRASH_WINDOW_MILLIS = 60_000L

        fun isSameCrash(report: CrashReport, record: ExitRecord): Boolean = report.kind == CrashKind.Jvm &&
            report.pid == record.pid &&
            kotlin.math.abs(record.timestamp - report.timeMillis) <= SAME_CRASH_WINDOW_MILLIS
    }
}

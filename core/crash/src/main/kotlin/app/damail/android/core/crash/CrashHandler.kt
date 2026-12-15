package app.damail.android.core.crash

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The process-wide uncaught-exception handler. It runs while the process dies, so it uses nothing
 * but plain file I/O (no DI, no coroutines, no UI), swallows every failure, and always hands the
 * exception on to the previous handler, which still ends the process the usual way.
 */
class CrashHandler(
    private val store: CrashStore,
    private val builder: ReportBuilder,
    private val previous: Thread.UncaughtExceptionHandler?,
    private val debugLog: ((String) -> Unit)? = null,
) : Thread.UncaughtExceptionHandler {
    private val handling = AtomicBoolean(false)

    override fun uncaughtException(thread: Thread, error: Throwable) {
        // One report per dying process, even when several threads fail together.
        if (handling.compareAndSet(false, true)) {
            try {
                val report = builder.fromThrowable(thread, error)
                store.save(report)
                debugLog?.invoke(ReportText.format(report))
            } catch (_: Throwable) {
                // Nothing may get in the way of the previous handler. The system's own exit record
                // (REASON_CRASH) still lets the next start report that a crash happened.
            }
        }
        try {
            previous?.uncaughtException(thread, error)
        } catch (_: Throwable) {
        }
    }

    companion object {
        /** Directory of stored reports inside the app's private files. */
        fun directory(context: Context): File = File(context.filesDir, "crashes")

        /** Installs the handler in front of the current default one. Call first thing in `Application`. */
        fun install(context: Context, config: CrashConfig, redactor: Redactor = Redactor.Default): CrashHandler {
            val app = context.applicationContext ?: context
            val builder = ReportBuilder(config, redactor, locale = { localeOf(app) })
            val handler = CrashHandler(
                store = CrashStore(directory(context)),
                builder = builder,
                previous = Thread.getDefaultUncaughtExceptionHandler(),
                debugLog = if (config.debug) DebugLog::log else null,
            )
            Thread.setDefaultUncaughtExceptionHandler(handler)
            return handler
        }
    }
}

/** The app's language tag (per-app language included). */
internal fun localeOf(context: Context): String = try {
    context.resources.configuration.locales[0].toLanguageTag()
} catch (_: Throwable) {
    ""
}

/** Debug builds also print reports to logcat, in chunks the log buffer does not cut. */
internal object DebugLog {
    const val TAG = "DamailCrash"
    private const val CHUNK = 3_500

    fun log(text: String) {
        text.lineSequence().chunkedByLength(CHUNK).forEach { Log.e(TAG, it) }
    }

    private fun Sequence<String>.chunkedByLength(max: Int): Sequence<String> = sequence {
        val current = StringBuilder()
        for (line in this@chunkedByLength) {
            if (current.isNotEmpty() && current.length + line.length + 1 > max) {
                yield(current.toString())
                current.clear()
            }
            if (current.isNotEmpty()) current.append('\n')
            current.append(line.take(max))
        }
        if (current.isNotEmpty()) yield(current.toString())
    }
}

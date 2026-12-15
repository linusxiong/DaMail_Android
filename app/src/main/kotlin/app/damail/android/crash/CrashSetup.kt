package app.damail.android.crash

import app.damail.android.BuildConfig
import app.damail.android.core.crash.CrashConfig
import app.damail.android.core.crash.CrashReporter
import app.damail.android.core.crash.KnownValues
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.SessionState
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the crash module needs to know about this build. The DSN is empty when the build turned uploading off. */
internal fun crashConfig() = CrashConfig(
    versionName = BuildConfig.VERSION_NAME,
    versionCode = BuildConfig.VERSION_CODE.toLong(),
    debug = BuildConfig.DEBUG,
    dsn = BuildConfig.CRASH_DSN,
)

/**
 * Registers the reporter in the graph (the diagnostics screens reach it there), keeps the server's
 * host in the redactor's known values, and runs the once-per-start work: turning exits the system
 * recorded (native crashes, ANRs) into reports and applying a remembered choice.
 */
internal fun startCrashReporting(graph: AppGraph) {
    val reporter = CrashReporter.create(graph.context, crashConfig())
    graph.singleton(CrashReporter::class) { reporter }
    graph.appScope.launch {
        // The configured server (and the last one used, kept after sign-out) must never appear in a report.
        combine(graph.session.state, graph.session.lastSignIn) { state, last ->
            val signedIn = (state as? SessionState.SignedIn)?.session?.serverUrl
            listOfNotNull(signedIn, last.first.takeIf { it.isNotEmpty() })
                .mapNotNull { it.toHttpUrlOrNull()?.host }
                .toSet()
        }.collect { KnownValues.values = it }
    }
    graph.appScope.launch { reporter.start() }
}

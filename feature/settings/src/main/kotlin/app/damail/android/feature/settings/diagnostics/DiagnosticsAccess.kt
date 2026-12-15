package app.damail.android.feature.settings.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.damail.android.core.crash.CrashConfig
import app.damail.android.core.crash.CrashReporter
import app.damail.android.core.data.AppGraph

/**
 * The app's reporter. `DamailApplication` registers the real one (with the build's upload address);
 * anything that asks first, such as a screen test, gets one that keeps reports but never uploads.
 */
fun AppGraph.crashReporter(): CrashReporter = singleton { graph ->
    CrashReporter.create(graph.context, CrashConfig(versionName = graph.versionName, versionCode = 0, debug = graph.isDebug, dsn = ""))
}

/**
 * Extra rows for the diagnostics page that only debug builds provide (crash triggers). Release builds
 * leave it null and do not even contain the code (`app/src/release`).
 */
val LocalDiagnosticsDebugTools = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

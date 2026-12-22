package app.damail.android.crash

import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupRow

/**
 * Debug builds only (this file lives in `src/debug`; `src/release` has a null stand-in): rows on the
 * diagnostics page that kill the app the three ways reports are collected for. English on purpose.
 */
internal val debugCrashTools: (@Composable () -> Unit)? = { DebugCrashTools() }

private const val SIGABRT = 6
private const val ANR_BLOCK_MILLIS = 45_000L

@Composable
private fun DebugCrashTools() {
    val graph = LocalAppGraph.current
    GroupCard(Modifier.padding(top = GroupDefaults.Gap)) {
        GroupRow(
            title = "Crash now (debug): exception",
            onClick = { throw IllegalStateException("Synthetic test crash (DaMail debug build)") },
        )
        GroupRow(
            title = "Crash now (debug): exception with server address",
            // The message carries the configured server and made-up secrets: the report must show none of them.
            onClick = {
                val server = (graph.session.state.value as? SessionState.SignedIn)?.session?.serverUrl ?: "https://mail.example.com"
                throw java.io.IOException(
                    "Synthetic test crash: unable to reach $server/api/v1/threads as alice@example.com " +
                        "(Cookie: dm_session=abc123def456; Authorization: Bearer abcdef1234567890) via mail.example.com:8787 / 203.0.113.7",
                )
            },
        )
        GroupRow(
            title = "Crash now (debug): ANR",
            // Blocks the main thread; touching the screen afterwards makes the system declare the ANR.
            onClick = { Handler(Looper.getMainLooper()).post { Thread.sleep(ANR_BLOCK_MILLIS) } },
        )
        GroupRow(
            divider = false,
            title = "Crash now (debug): native",
            // SIGABRT from inside the process: debuggerd writes a tombstone and the system records REASON_CRASH_NATIVE.
            onClick = { Process.sendSignal(Process.myPid(), SIGABRT) },
        )
    }
}

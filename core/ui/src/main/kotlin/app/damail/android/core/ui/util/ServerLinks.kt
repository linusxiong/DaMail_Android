package app.damail.android.core.ui.util

import androidx.compose.runtime.Composable
import app.damail.android.core.network.ServerUrls
import app.damail.android.core.ui.LocalAppGraph

/**
 * Absolute URL of a page or file on the signed-in instance, e.g. `webUrl("/settings/accounts")` for
 * "open on the web" entries (ADR 0006). Null when signed out.
 */
@Composable
fun webUrl(path: String): String? {
    val base = LocalAppGraph.current.session.current() ?: return null
    return ServerUrls.resolve(base, path).toString()
}

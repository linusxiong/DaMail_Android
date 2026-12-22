package app.damail.android.feature.reader

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.damail.android.core.ui.navigation.Route
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Registers the conversation view and the message-source viewer. */
fun NavEntryBuilder.readerEntries() {
    entry<Route.Thread> {
        // Read when it is asked for, not here: it changes with every frame of a page transition.
        val transition = rememberUpdatedState(LocalNavTransitionScope.current)
        ThreadScreen(it, depth = remember { { transition.value.relativeDepth } })
    }
    entry<Route.MessageSource> { MessageSourceScreen(it.messageId) }
}

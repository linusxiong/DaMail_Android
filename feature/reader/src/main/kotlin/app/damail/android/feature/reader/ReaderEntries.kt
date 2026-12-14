package app.damail.android.feature.reader

import app.damail.android.core.ui.navigation.Route
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Registers the conversation view and the message-source viewer. */
fun NavEntryBuilder.readerEntries() {
    entry<Route.Thread> { ThreadScreen(it) }
    entry<Route.MessageSource> { MessageSourceScreen(it.messageId) }
}

package app.damail.android.feature.assistant

import app.damail.android.core.ui.navigation.Route
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.assistantEntries() {
    entry<Route.AssistantChat> { ChatScreen(it) }
}

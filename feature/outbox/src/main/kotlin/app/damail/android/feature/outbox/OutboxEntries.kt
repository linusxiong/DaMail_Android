package app.damail.android.feature.outbox

import app.damail.android.core.ui.navigation.Route
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.outboxEntries() {
    entry<Route.Outbox> { OutboxScreen() }
}

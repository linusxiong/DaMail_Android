package app.damail.android.feature.outbox

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.outboxEntries() {
    entry<Route.Outbox> { PlaceholderPage(title = "Outbox", onBack = rememberPop()) }
}

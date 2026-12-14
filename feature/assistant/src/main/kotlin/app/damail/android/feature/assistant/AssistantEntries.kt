package app.damail.android.feature.assistant

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Assistant tab root: conversation list. */
@Composable
fun AssistantTab(bottomInset: Dp) {
    PlaceholderPage(title = "Assistant", onBack = null, bottomInset = bottomInset)
}

fun NavEntryBuilder.assistantEntries() {
    entry<Route.AssistantChat> { PlaceholderPage(title = "Chat", onBack = rememberPop()) }
}

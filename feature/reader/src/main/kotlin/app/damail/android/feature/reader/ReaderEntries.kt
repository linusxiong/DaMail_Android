package app.damail.android.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.readerEntries() {
    entry<Route.Thread> { PlaceholderPage(title = "Thread", onBack = rememberPop()) }
}

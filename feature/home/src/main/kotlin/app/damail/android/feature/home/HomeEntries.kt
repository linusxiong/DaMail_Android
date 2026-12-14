package app.damail.android.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Overview tab root. */
@Composable
fun HomeTab(bottomInset: Dp) {
    PlaceholderPage(title = "Overview", onBack = null, bottomInset = bottomInset)
}

fun NavEntryBuilder.homeEntries() {
    entry<Route.Analytics> { PlaceholderPage(title = "Analytics", onBack = rememberPop()) }
    entry<Route.Reports> { PlaceholderPage(title = "Reports", onBack = rememberPop()) }
    entry<Route.Report> { PlaceholderPage(title = "Report", onBack = rememberPop()) }
}

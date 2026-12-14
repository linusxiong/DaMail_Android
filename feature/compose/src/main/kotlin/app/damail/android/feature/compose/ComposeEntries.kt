package app.damail.android.feature.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.composeEntries() {
    entry<Route.Compose> { PlaceholderPage(title = "Compose", onBack = rememberPop()) }
}

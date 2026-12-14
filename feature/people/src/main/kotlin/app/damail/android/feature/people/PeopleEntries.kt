package app.damail.android.feature.people

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.peopleEntries() {
    entry<Route.Contacts> { PlaceholderPage(title = "Contacts", onBack = rememberPop()) }
    entry<Route.Subscriptions> { PlaceholderPage(title = "Subscriptions", onBack = rememberPop()) }
}

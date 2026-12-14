package app.damail.android.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Settings tab root. */
@Composable
fun SettingsTab(bottomInset: Dp) {
    PlaceholderPage(title = "Settings", onBack = null, bottomInset = bottomInset)
}

fun NavEntryBuilder.settingsEntries() {
    entry<Route.Mailboxes> { PlaceholderPage(title = "Mailboxes", onBack = rememberPop()) }
    entry<Route.Appearance> { PlaceholderPage(title = "Appearance", onBack = rememberPop()) }
    entry<Route.NotificationSettings> { PlaceholderPage(title = "Notifications", onBack = rememberPop()) }
    entry<Route.About> { PlaceholderPage(title = "About", onBack = rememberPop()) }
}

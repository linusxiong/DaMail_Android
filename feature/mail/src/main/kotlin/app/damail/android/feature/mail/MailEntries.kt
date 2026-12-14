package app.damail.android.feature.mail

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.component.PlaceholderPage
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Mail tab root: the unified inbox. */
@Composable
fun MailTab(bottomInset: Dp) {
    PlaceholderPage(title = "Mail", onBack = null, bottomInset = bottomInset)
}

fun NavEntryBuilder.mailEntries() {
    entry<Route.Mailbox> { PlaceholderPage(title = it.filter.title ?: "Mailbox", onBack = rememberPop()) }
    entry<Route.Search> { PlaceholderPage(title = "Search", onBack = rememberPop()) }
}

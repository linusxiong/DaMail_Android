package app.damail.android.feature.mail

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.feature.mail.list.MailListScreen
import app.damail.android.feature.mail.search.SearchScreen
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Mail tab root: the unified inbox, switchable to any view, mailbox, folder, category or label. */
@Composable
fun MailTab(bottomInset: Dp) {
    MailListScreen(initialFilter = MailFilter(), bottomInset = bottomInset, onBack = null, vmKey = "mail-tab")
}

fun NavEntryBuilder.mailEntries() {
    entry<Route.Mailbox> { MailListScreen(initialFilter = it.filter, bottomInset = 0.dp, onBack = rememberPop(), vmKey = null) }
    entry<Route.Search> { SearchScreen(scope = it.filter) }
}

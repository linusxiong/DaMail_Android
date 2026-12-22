package app.damail.android.feature.mail

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.feature.mail.list.MailListScreen
import app.damail.android.feature.mail.mailboxes.MailboxesScreen
import app.damail.android.feature.mail.search.SearchScreen
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Mail tab root: the mailboxes page. The lists it opens (`Route.Mailbox`) are pushed over the tabs. */
@Composable
fun MailTab(bottomInset: Dp) {
    MailboxesScreen(bottomInset)
}

fun NavEntryBuilder.mailEntries() {
    entry<Route.Mailbox> { MailListScreen(initialFilter = it.filter, bottomInset = 0.dp, onBack = rememberPop(), vmKey = null) }
    entry<Route.Search> { SearchScreen(scope = it.filter) }
}

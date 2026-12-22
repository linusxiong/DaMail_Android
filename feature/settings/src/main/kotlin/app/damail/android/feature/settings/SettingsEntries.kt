package app.damail.android.feature.settings

import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.settings.about.AboutScreen
import app.damail.android.feature.settings.about.LicensesScreen
import app.damail.android.feature.settings.appearance.AppearanceScreen
import app.damail.android.feature.settings.diagnostics.DiagnosticReportScreen
import app.damail.android.feature.settings.diagnostics.DiagnosticsScreen
import app.damail.android.feature.settings.language.LanguageScreen
import app.damail.android.feature.settings.mailboxes.MailboxesScreen
import app.damail.android.feature.settings.notifications.NotificationSettingsScreen
import app.damail.android.feature.settings.web.WebPagesScreen
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.settingsEntries() {
    entry<Route.Mailboxes> { MailboxesScreen() }
    entry<Route.Appearance> { AppearanceScreen() }
    entry<Route.LanguageSettings> { LanguageScreen() }
    entry<Route.NotificationSettings> { NotificationSettingsScreen() }
    entry<Route.About> { AboutScreen() }
    entry<Route.WebPages> { WebPagesScreen() }
    entry<Route.Licenses> { LicensesScreen() }
    entry<Route.Diagnostics> { DiagnosticsScreen() }
    entry<Route.DiagnosticReport> { DiagnosticReportScreen(it.id) }
}

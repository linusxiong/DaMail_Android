package app.damail.android.feature.people

import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.people.contacts.ContactsScreen
import app.damail.android.feature.people.subscriptions.SubscriptionsScreen
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.peopleEntries() {
    entry<Route.Contacts> { ContactsScreen() }
    entry<Route.Subscriptions> { SubscriptionsScreen() }
}

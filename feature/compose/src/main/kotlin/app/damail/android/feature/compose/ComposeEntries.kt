package app.damail.android.feature.compose

import app.damail.android.core.ui.navigation.Route
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

fun NavEntryBuilder.composeEntries() {
    entry<Route.Compose> { route -> ComposeScreen(route) }
}

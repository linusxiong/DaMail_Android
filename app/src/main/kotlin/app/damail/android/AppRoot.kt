package app.damail.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.MainTab
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.assistant.assistantEntries
import app.damail.android.feature.auth.AuthHost
import app.damail.android.feature.compose.composeEntries
import app.damail.android.feature.home.homeEntries
import app.damail.android.feature.mail.mailEntries
import app.damail.android.feature.outbox.outboxEntries
import app.damail.android.feature.people.peopleEntries
import app.damail.android.feature.reader.readerEntries
import app.damail.android.feature.settings.diagnostics.CrashReportPrompt
import app.damail.android.feature.settings.notifications.NotificationPermissionPrompt
import app.damail.android.feature.settings.settingsEntries
import app.damail.android.feature.settings.update.UpdatePrompt
import kotlinx.coroutines.flow.MutableStateFlow
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack

@Composable
fun AppRoot(pendingRoute: MutableStateFlow<Route?>) {
    // Root scaffold: owns no insets and no chrome. miuix renders every dialog/popup in the
    // outermost Scaffold's host (renderInRootScaffold), so with this one in place an overlay works
    // wherever a screen declares it, even outside its own PageScaffold (docs/mistakes.md).
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) {
        // Setup wizard while signed out, the app once signed in, "verify access again" over it (feature:auth).
        AuthHost { SignedInApp(pendingRoute) }
    }
}

private const val MAX_SAVED_ORDER = 300

@Composable
private fun SignedInApp(pendingRoute: MutableStateFlow<Route?>) {
    // Like Mail on iOS: the app opens in the inbox, and going back from it leads to the mailbox list (the tabs).
    val backStack = rememberNavBackStack<Route>(Route.Main, Route.Mailbox(MailFilter()))
    // Kept across activity recreation (dark mode, rotation, font size), like the back stack itself.
    val savedTab = rememberSaveable { mutableStateOf(MainTab.Mail) }
    val savedOrder = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val navigator = remember(backStack) { Navigator(backStack, savedTab.value, savedOrder.value) }
    LaunchedEffect(navigator) { snapshotFlow { navigator.tab }.collect { savedTab.value = it } }
    LaunchedEffect(navigator) {
        // Bounded: it goes into the saved instance state, which has a small size limit.
        snapshotFlow { navigator.threadOrder }.collect { savedOrder.value = ArrayList(it.take(MAX_SAVED_ORDER)) }
    }
    val pending by pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(pending) {
        pending?.let {
            navigator.push(it)
            pendingRoute.value = null
        }
    }
    CompositionLocalProvider(LocalNavigator provides navigator) {
        // Launch prompts live beside the pages, not on one of them: the app opens on the inbox, above the tabs (ADR 0028).
        // Inside AuthHost, so never during the setup wizard.
        NotificationPermissionPrompt()
        CrashReportPrompt()
        // Daily check for a new app version while in front, and the one-time "new version" dialog (ADR 0027).
        UpdatePrompt()
        val quiet = remember { QuietTime() }
        NavDisplay(backStack = backStack, modifier = quiet.modifier, onBack = navigator::pop, transition = PageTransition) {
            // Back is the system gesture (predictive back), handled by NavDisplay.
            entry<Route.Main> {
                val transition = LocalNavTransitionScope.current
                DeferredTabs(revealed = { transition.relativeDepth < 1f }, quiet) { MainScreen(quiet) }
            }
            mailEntries()
            readerEntries()
            composeEntries()
            outboxEntries()
            homeEntries()
            peopleEntries()
            assistantEntries()
            settingsEntries()
        }
    }
}

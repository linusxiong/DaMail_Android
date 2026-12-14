package app.damail.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.assistant.assistantEntries
import app.damail.android.feature.auth.SignInScreen
import app.damail.android.feature.compose.composeEntries
import app.damail.android.feature.home.homeEntries
import app.damail.android.feature.mail.mailEntries
import app.damail.android.feature.outbox.outboxEntries
import app.damail.android.feature.people.peopleEntries
import app.damail.android.feature.reader.readerEntries
import app.damail.android.feature.settings.settingsEntries
import kotlinx.coroutines.flow.MutableStateFlow
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack

@Composable
fun AppRoot(pendingRoute: MutableStateFlow<Route?>) {
    val graph = LocalAppGraph.current
    val state by graph.session.state.collectAsStateWithLifecycle()
    // Root scaffold: owns no insets and no chrome. miuix renders every dialog/popup in the
    // outermost Scaffold's host (renderInRootScaffold), so with this one in place an overlay works
    // wherever a screen declares it, even outside its own PageScaffold (docs/mistakes.md).
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) {
        when (state) {
            SessionState.Loading -> Box(Modifier.fillMaxSize())
            SessionState.SignedOut -> SignInScreen()
            is SessionState.SignedIn -> SignedInApp(pendingRoute)
        }
    }
}

@Composable
private fun SignedInApp(pendingRoute: MutableStateFlow<Route?>) {
    val backStack = rememberNavBackStack<Route>(Route.Main)
    val navigator = remember(backStack) { Navigator(backStack) }
    val pending by pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(pending) {
        pending?.let {
            navigator.push(it)
            pendingRoute.value = null
        }
    }
    CompositionLocalProvider(LocalNavigator provides navigator) {
        NavDisplay(backStack = backStack, onBack = navigator::pop) {
            // Back is the system gesture (predictive back), handled by NavDisplay.
            entry<Route.Main> { MainScreen() }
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

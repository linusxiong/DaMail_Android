package app.damail.android.feature.auth

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.ui.LocalAppGraph
import kotlinx.coroutines.flow.first

/**
 * Everything between "not signed in" and "the app": the setup wizard while signed out (and for its last steps right after
 * signing in), then [content]; over [content] the "verify access again" prompt for a gate that stopped answering.
 */
@Composable
fun AuthHost(content: @Composable () -> Unit) {
    val graph = LocalAppGraph.current
    val vm: OnboardingViewModel =
        viewModel(factory = viewModelFactory { initializer { onboardingViewModel(graph, createSavedStateHandle()) } })
    val session by graph.session.state.collectAsStateWithLifecycle()
    val holding by vm.holding.collectAsStateWithLifecycle()
    when {
        session is SessionState.Loading -> Box(Modifier.fillMaxSize())

        session is SessionState.SignedIn && !holding ->
            Box(Modifier.fillMaxSize()) {
                content()
                AccessPrompt()
            }

        else -> OnboardingScreen(vm)
    }
}

private fun onboardingViewModel(graph: AppGraph, saved: SavedStateHandle) = OnboardingViewModel(
    setup = graph.session,
    needsNotificationStep = { NotificationPermission.needsAsking(graph.context) && graph.settingsStore.settings.first().notifications },
    markNotificationsAsked = { graph.settingsStore.markNotificationPromptShown() },
    saved = saved,
)

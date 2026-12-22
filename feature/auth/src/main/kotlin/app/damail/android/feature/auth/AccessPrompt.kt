package app.damail.android.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.damail.android.core.data.session.SetupFlow
import app.damail.android.core.network.AccessGate
import app.damail.android.core.network.GateInfo
import app.damail.android.core.network.GateReason
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.AppAlert
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The signed-in app's side of an access gate that stopped answering: ask to verify again, then run the same gate steps. */
class AccessPromptViewModel(private val setup: SetupFlow, private val accessGate: AccessGate) : ViewModel() {
    private val _verifying = MutableStateFlow(false)
    val verifying: StateFlow<Boolean> = _verifying.asStateFlow()

    val gate = GateController(setup, viewModelScope) { _verifying.value = false }

    fun verify(info: GateInfo) {
        gate.show(info)
        _verifying.value = true
        // The token that was used (and is now refused) is the one to fix: its client ID is the usual starting point.
        viewModelScope.launch { gate.prefillClientId(setup.lastGateClientId.first()) }
    }

    fun cancel() {
        gate.closeBrowser()
        _verifying.value = false
    }

    /** The user closed the prompt: stay quiet for a while (the gate answers every request the same way). */
    fun later() = accessGate.postpone()

    fun gateTarget() = setup.gateTarget()
}

/**
 * Shown over the app when the gate in front of the server stopped a request (the gate cookie expired, or the service token
 * was revoked). The DaMail session stays; screens recover on their own once access is back (live events reconnect and
 * nudge them, retry buttons work again).
 */
@Composable
internal fun AccessPrompt() {
    val graph = LocalAppGraph.current
    val accessGate = graph.network.accessGate
    val challenge by accessGate.challenge.collectAsStateWithLifecycle()
    val vm: AccessPromptViewModel =
        viewModel(factory = viewModelFactory { initializer { AccessPromptViewModel(graph.session, accessGate) } })
    val verifying by vm.verifying.collectAsStateWithLifecycle()
    val gate by vm.gate.state.collectAsStateWithLifecycle()
    val info = challenge
    val rejected = info?.reason == GateReason.TokenRejected
    AppAlert(
        show = info != null && !verifying,
        title = stringResource(if (rejected) R.string.auth_access_title_token else R.string.auth_access_title),
        message = info?.host,
        confirmText = stringResource(R.string.auth_access_verify),
        onConfirm = { info?.let(vm::verify) },
        dismissText = stringResource(R.string.auth_access_later),
        onDismissRequest = vm::later,
    )
    if (verifying) {
        BackHandler(enabled = !gate.browsing) { vm.cancel() }
        val target = vm.gateTarget()
        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
            if (gate.browsing && target != null) {
                GateBrowser(
                    server = target,
                    verify = vm.gate::onBrowserCookies,
                    onDone = vm.gate::closeBrowser,
                    onCancel = vm.gate::closeBrowser,
                )
            } else {
                GatePage(gate, vm.gate, onBack = vm::cancel)
            }
        }
    }
}

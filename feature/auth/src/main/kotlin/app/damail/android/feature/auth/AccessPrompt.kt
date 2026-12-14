package app.damail.android.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import app.damail.android.core.ui.component.PageScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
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
    OverlayDialog(
        show = info != null && !verifying,
        title = stringResource(if (rejected) R.string.auth_access_title_token else R.string.auth_access_title),
        summary = info?.host,
        onDismissRequest = vm::later,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            TextButton(text = stringResource(R.string.auth_access_later), onClick = vm::later, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(R.string.auth_access_verify),
                onClick = { info?.let(vm::verify) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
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
                PageScaffold(title = stringResource(R.string.auth_gate_title), onBack = vm::cancel, largeTitle = false) { padding ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .consumeWindowInsets(padding)
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(padding)
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GateForm(
                            state = gate,
                            onBrowser = vm.gate::openBrowser,
                            onClientId = vm.gate::onClientId,
                            onSecret = vm.gate::onSecret,
                            onVerify = vm.gate::submitToken,
                        )
                    }
                }
            }
        }
    }
}

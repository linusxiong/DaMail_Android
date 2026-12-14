package app.damail.android.feature.auth

import androidx.compose.runtime.Immutable
import app.damail.android.core.data.session.ServerProbe
import app.damail.android.core.data.session.SetupFlow
import app.damail.android.core.data.session.SignInError
import app.damail.android.core.network.GateInfo
import app.damail.android.core.network.GateReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Why the last attempt to pass the gate did not work. */
sealed interface GateError {
    /** The service token was refused: wrong, disabled, expired or deleted. */
    data object TokenRejected : GateError

    /** The gate still stands in the way. */
    data object NotPassed : GateError

    data class Other(val error: SignInError) : GateError
}

@Immutable
data class GateUiState(
    /** What the gate said; null until one was found. */
    val info: GateInfo? = null,
    val clientId: String = "",
    val clientSecret: String = "",
    val busy: Boolean = false,
    val error: GateError? = null,
    /** The in-app browser for the gate's own sign-in is open. */
    val browsing: Boolean = false,
) {
    val showToken: Boolean get() = info?.supportsServiceToken != false
    val canVerifyToken: Boolean get() = !busy && clientId.isNotBlank() && clientSecret.isNotBlank()
}

/**
 * Getting past an access gate (Cloudflare Access, SSO proxy …), either by signing in with the gate in a browser or with
 * a service token. Shared by the setup wizard and the "verify again" prompt; [passed] runs once the gate let us through.
 */
class GateController(private val setup: SetupFlow, private val scope: CoroutineScope, private val passed: () -> Unit) {
    private val _state = MutableStateFlow(GateUiState())
    val state: StateFlow<GateUiState> = _state.asStateFlow()

    /** A gate answered: show the options. A rejected token is the one thing worth saying, and where to fix it. */
    fun show(info: GateInfo) = _state.update {
        it.copy(
            info = info,
            busy = false,
            browsing = false,
            error = if (info.reason == GateReason.TokenRejected) GateError.TokenRejected else null,
        )
    }

    fun prefillClientId(clientId: String) = _state.update { if (it.clientId.isEmpty()) it.copy(clientId = clientId) else it }

    fun onClientId(value: String) = _state.update { it.copy(clientId = value.trim(), error = null) }

    fun onSecret(value: String) = _state.update { it.copy(clientSecret = value.trim(), error = null) }

    fun openBrowser() = _state.update { it.copy(browsing = true, error = null) }

    fun closeBrowser() = _state.update { it.copy(browsing = false) }

    fun submitToken() {
        val s = _state.value
        if (!s.canVerifyToken) return
        _state.update { it.copy(busy = true, error = null) }
        scope.launch {
            val result = setup.verifyWithServiceToken(s.clientId, s.clientSecret)
            _state.update { it.copy(busy = false, clientSecret = if (result is ServerProbe.Ready) "" else it.clientSecret) }
            when (result) {
                is ServerProbe.Ready -> passed()

                is ServerProbe.Gated ->
                    _state.update {
                        it.copy(
                            info = result.info,
                            error = if (result.info.reason ==
                                GateReason.TokenRejected
                            ) {
                                GateError.TokenRejected
                            } else {
                                GateError.NotPassed
                            },
                        )
                    }

                is ServerProbe.Failed -> _state.update { it.copy(error = GateError.Other(result.error)) }
            }
        }
    }

    /**
     * The in-app browser reached the server again; [cookieHeader] is what the system cookie store holds for it.
     * True when the gate let us through (the browser can close), false when the user is still in the middle of it.
     */
    suspend fun onBrowserCookies(cookieHeader: String?): Boolean = when (setup.verifyWithGateCookies(cookieHeader)) {
        is ServerProbe.Ready -> {
            _state.update { it.copy(browsing = false, error = null) }
            passed()
            true
        }

        else -> false
    }
}

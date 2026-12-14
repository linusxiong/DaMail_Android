package app.damail.android.feature.auth

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.session.ServerProbe
import app.damail.android.core.data.session.SetupFlow
import app.damail.android.core.data.session.SignInError
import app.damail.android.core.network.ServerUrls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The setup wizard, in order. [Gate] only shows up when an access gate stands in front of the server. */
enum class Step { Welcome, Server, Gate, Account, Notifications, Done }

@Immutable
data class OnboardingUiState(
    val step: Step = Step.Welcome,
    /** False until the last server (if any) was read, and again after the wizard finished. */
    val started: Boolean = false,
    val server: String = "",
    /** Asking the server who it is. */
    val checking: Boolean = false,
    val serverError: SignInError? = null,
    val username: String = "",
    val password: String = "",
    val busy: Boolean = false,
    val error: SignInError? = null,
    /** The address was probed and a gate stands in front of it (back from the account step goes to the gate). */
    val gated: Boolean = false,
    /** The welcome step is part of this run (not when a signed-out user comes back to the server step). */
    val hasWelcome: Boolean = false,
) {
    val insecure: Boolean get() = server.trim().startsWith("http://", ignoreCase = true)
    val canSubmitServer: Boolean get() = !checking && server.isNotBlank()
    val canSubmitAccount: Boolean get() = !busy && username.isNotBlank() && password.isNotEmpty()

    /** The normalized server's host name, for the account step. */
    val host: String? get() = ServerUrls.normalize(server)?.host

    /** Back moves between steps while there is a previous one; otherwise the system handles it. */
    val canGoBack: Boolean get() = step == Step.Gate || step == Step.Account || (step == Step.Server && hasWelcome)
}

/**
 * Step logic of the setup wizard: welcome, server (probed: DaMail? gated?), the gate when there is one, account sign-in,
 * notification permission (Android 13+), done. Survives rotation (ViewModel) and process death ([saved]: step, server,
 * user name, never a password or secret).
 *
 * [holding] keeps the wizard on screen after the account signed in, until the last steps are done.
 */
class OnboardingViewModel(
    private val setup: SetupFlow,
    /** Whether the notification permission step applies right now (Android 13+, not granted yet). */
    private val needsNotificationStep: suspend () -> Boolean,
    /** Tells the one-time prompt the main screen would show later that the question was asked. */
    private val markNotificationsAsked: suspend () -> Unit,
    private val saved: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    private val _holding = MutableStateFlow(false)
    val holding: StateFlow<Boolean> = _holding.asStateFlow()

    val gate = GateController(setup, viewModelScope) { goTo(Step.Account) }

    /** Reads the last server and decides where to start. Safe to call on every composition. */
    fun begin() {
        if (_state.value.started) return
        viewModelScope.launch {
            val (lastServer, lastUser) = setup.lastSignIn.first()
            gate.prefillClientId(setup.lastGateClientId.first())
            val server = saved.get<String>(KEY_SERVER) ?: lastServer
            val restored = saved.get<String>(KEY_STEP)?.let { name -> Step.entries.firstOrNull { it.name == name } }
            // A signed-out user comes back to the server step with the last server filled in; a new one starts at the welcome.
            val step = restored?.takeIf { it.canResume } ?: if (server.isNotEmpty()) Step.Server else Step.Welcome
            _state.update {
                it.copy(
                    started = true,
                    step = step,
                    server = server,
                    username = saved.get<String>(KEY_USER) ?: lastUser,
                    hasWelcome = step == Step.Welcome,
                    gated = saved.get<Boolean>(KEY_GATED) == true,
                )
            }
            // After process death the server probe (and so the gate's details) is gone: ask again, quietly.
            if (step == Step.Gate || step == Step.Account) probe()
        }
    }

    fun start() = goTo(Step.Server)

    /** The server the in-app browser should open. */
    fun gateTarget() = setup.gateTarget()

    fun onServer(value: String) = _state.update { it.copy(server = value, serverError = null) }.also { saved[KEY_SERVER] = value }

    fun onUsername(value: String) = _state.update { it.copy(username = value, error = null) }.also { saved[KEY_USER] = value }

    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    /** Server step: normalizes the address, asks it who it is, and moves on to the gate or the account. */
    fun submitServer() {
        if (_state.value.canSubmitServer) probe()
    }

    private fun probe() {
        val server = _state.value.server
        _state.update { it.copy(checking = true, serverError = null) }
        viewModelScope.launch {
            val result = setup.probe(server)
            _state.update { it.copy(checking = false) }
            when (result) {
                is ServerProbe.Ready -> {
                    _state.update { it.copy(gated = false) }
                    saved[KEY_GATED] = false
                    if (_state.value.step == Step.Server || _state.value.step == Step.Gate) goTo(Step.Account)
                }

                is ServerProbe.Gated -> {
                    gate.show(result.info)
                    _state.update { it.copy(gated = true) }
                    saved[KEY_GATED] = true
                    goTo(Step.Gate)
                }

                is ServerProbe.Failed -> _state.update { it.copy(serverError = result.error) }
            }
        }
    }

    /** Account step. The wizard is held on screen from here on: the session flips to signed-in before the last steps. */
    fun submitAccount() {
        val s = _state.value
        if (!s.canSubmitAccount) return
        _holding.value = true
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val error = setup.signIn(s.server, s.username, s.password)
            if (error == null) {
                _state.update { it.copy(busy = false, password = "") }
                goTo(if (needsNotificationStep()) Step.Notifications else Step.Done)
            } else {
                _holding.value = false
                _state.update { it.copy(busy = false) }
                if (error is SignInError.Gated) {
                    // The gate's cookie ran out between the steps.
                    gate.show(error.info)
                    goTo(Step.Gate)
                } else {
                    _state.update { it.copy(error = error) }
                }
            }
        }
    }

    /** The system dialog was answered, or skipped: either way the question has been asked. */
    fun notificationsAnswered() {
        viewModelScope.launch {
            markNotificationsAsked()
            goTo(Step.Done)
        }
    }

    /** Last step: hand over to the app. The next sign-out starts a fresh run. */
    fun finish() {
        _holding.value = false
        saved.remove<String>(KEY_STEP)
        saved.remove<String>(KEY_SERVER)
        saved.remove<String>(KEY_USER)
        saved.remove<Boolean>(KEY_GATED)
        gate.closeBrowser()
        _state.value = OnboardingUiState()
    }

    /** Back inside the wizard. False when there is nowhere to go (the system handles it). */
    fun back(): Boolean {
        val s = _state.value
        return when (s.step) {
            Step.Server -> if (s.hasWelcome) goTo(Step.Welcome).let { true } else false
            Step.Gate -> goTo(Step.Server).let { true }
            Step.Account -> goTo(if (s.gated) Step.Gate else Step.Server).let { true }
            else -> false
        }
    }

    private fun goTo(step: Step) {
        _state.update { it.copy(step = step) }
        if (step.canResume) saved[KEY_STEP] = step.name else saved.remove<String>(KEY_STEP)
    }

    /** Steps that make sense to come back to after the process was killed (the later ones need the signed-in state). */
    private val Step.canResume: Boolean get() = this == Step.Server || this == Step.Gate || this == Step.Account

    private companion object {
        const val KEY_STEP = "step"
        const val KEY_SERVER = "server"
        const val KEY_USER = "username"
        const val KEY_GATED = "gated"
    }
}

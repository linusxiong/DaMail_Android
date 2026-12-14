package app.damail.android.feature.auth

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.session.SessionRepository
import app.damail.android.core.data.session.SignInError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class SignInUiState(
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val busy: Boolean = false,
    val error: SignInError? = null,
) {
    val insecure: Boolean get() = server.trim().startsWith("http://", ignoreCase = true)
    val canSubmit: Boolean get() = !busy && server.isNotBlank() && username.isNotBlank() && password.isNotEmpty()
}

class SignInViewModel(private val session: SessionRepository) : ViewModel() {
    private val _state = MutableStateFlow(SignInUiState())
    val state: StateFlow<SignInUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val (server, username) = session.lastSignIn.first()
            _state.update { if (it.server.isEmpty() && it.username.isEmpty()) it.copy(server = server, username = username) else it }
        }
    }

    fun onServer(value: String) = _state.update { it.copy(server = value, error = null) }

    fun onUsername(value: String) = _state.update { it.copy(username = value, error = null) }

    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    fun submit() {
        val s = _state.value
        if (!s.canSubmit) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val error = session.signIn(s.server, s.username, s.password)
            // On success the session flow switches the app to the main screen.
            _state.update { it.copy(busy = false, error = error, password = if (error == null) "" else it.password) }
        }
    }
}

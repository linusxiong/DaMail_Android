package app.damail.android.feature.settings.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.model.UpdateStatus
import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.UpdateSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AboutUiState(
    val versionName: String,
    /** The server's view of GitHub's latest release; null until loaded. */
    val updates: UpdateStatus? = null,
    val loading: Boolean = true,
    /** Request failure (not the server's own `error` field, which is part of [updates]). */
    val error: Throwable? = null,
)

class AboutViewModel(private val source: UpdateSource, versionName: String) : ViewModel() {
    private val _state = MutableStateFlow(AboutUiState(versionName))
    val state: StateFlow<AboutUiState> = _state.asStateFlow()

    init {
        load(refresh = false)
    }

    /** Asks the server to look at GitHub again (it rate-limits this to once a minute). */
    fun check() = load(refresh = true)

    private fun load(refresh: Boolean) {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val status = source.status(refresh)
                _state.update { it.copy(updates = status, loading = false, error = null) }
            } catch (e: DamailException) {
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }
}

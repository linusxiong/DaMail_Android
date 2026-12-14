package app.damail.android.feature.settings.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.settings.SettingsStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NotificationSettingsUiState(
    /** The app-level switch. Whether the system lets us post is checked by the screen (it needs a Context). */
    val enabled: Boolean = true,
    val lastCheckedAt: Long? = null,
)

class NotificationSettingsViewModel(private val store: SettingsStore, states: NewMailStates) : ViewModel() {
    val state: StateFlow<NotificationSettingsUiState> =
        combine(store.settings, states.lastCheckedAt) { settings, checked -> NotificationSettingsUiState(settings.notifications, checked) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationSettingsUiState())

    /** Scheduling follows from the stored switch (see [BackgroundController]); nothing else to do here. */
    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch { store.setNotifications(enabled) }
    }
}

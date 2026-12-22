package app.damail.android.feature.settings.appearance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.data.settings.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AppearanceViewModel(private val store: SettingsStore) : ViewModel() {
    val settings: StateFlow<AppSettings> = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { store.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { store.setDynamicColor(enabled) }
    }

    fun setKeyColor(argb: Int) {
        viewModelScope.launch { store.setKeyColor(argb) }
    }

    fun setPureBlack(enabled: Boolean) {
        viewModelScope.launch { store.setPureBlack(enabled) }
    }

    fun setBlur(enabled: Boolean) {
        viewModelScope.launch { store.setBlur(enabled) }
    }

    fun setMailCategories(enabled: Boolean) {
        viewModelScope.launch { store.setMailCategories(enabled) }
    }
}

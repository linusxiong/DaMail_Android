package app.damail.android.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { System, Light, Dark }

/**
 * Device-local preferences. Server-side settings are configured on the web (ADR 0006).
 * App language is not stored here: it uses the platform per-app language (LocaleManager).
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val notifications: Boolean = true,
    val loadRemoteImages: Boolean = false,
)

class SettingsStore(private val store: DataStore<Preferences>) {
    private object Keys {
        val theme = stringPreferencesKey("theme_mode")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val notifications = booleanPreferencesKey("notifications")
        val remoteImages = booleanPreferencesKey("load_remote_images")
        val notificationPrompted = booleanPreferencesKey("notification_prompted")
    }

    val settings: Flow<AppSettings> =
        store.data
            .map { p ->
                val d = AppSettings()
                AppSettings(
                    themeMode = p[Keys.theme]?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } } ?: d.themeMode,
                    dynamicColor = p[Keys.dynamic] ?: d.dynamicColor,
                    notifications = p[Keys.notifications] ?: d.notifications,
                    loadRemoteImages = p[Keys.remoteImages] ?: d.loadRemoteImages,
                )
            }.distinctUntilChanged()

    suspend fun setThemeMode(value: ThemeMode) = store.edit { it[Keys.theme] = value.name }

    suspend fun setDynamicColor(value: Boolean) = store.edit { it[Keys.dynamic] = value }

    suspend fun setNotifications(value: Boolean) = store.edit { it[Keys.notifications] = value }

    suspend fun setLoadRemoteImages(value: Boolean) = store.edit { it[Keys.remoteImages] = value }

    /** Whether the one-time POST_NOTIFICATIONS prompt after sign-in was already shown (never nag). */
    suspend fun notificationPromptShown(): Boolean = store.data.first()[Keys.notificationPrompted] ?: false

    suspend fun markNotificationPromptShown() = store.edit { it[Keys.notificationPrompted] = true }
}

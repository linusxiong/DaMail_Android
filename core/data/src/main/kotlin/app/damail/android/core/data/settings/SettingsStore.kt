package app.damail.android.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
    /** Monet (wallpaper or seed based) colors. Off by default: the plain miuix palette. */
    val dynamicColor: Boolean = false,
    /** ARGB seed for Monet; 0 = the system wallpaper colors. Only used while [dynamicColor] is on. */
    val keyColor: Int = 0,
    /** Black page background in the dark theme (only visible with Monet, whose dark surface is tinted). */
    val pureBlack: Boolean = false,
    /** Blurred translucent top bar and liquid-glass bottom tabs. */
    val blur: Boolean = true,
    val notifications: Boolean = true,
    val loadRemoteImages: Boolean = false,
    /** Inbox split into tabs (Primary, [inboxTabs], All Mail); false = one plain list. */
    val mailCategories: Boolean = true,
    /** The tabs between "Primary" and "All Mail", in their order. */
    val inboxTabs: List<InboxTabSpec> = DefaultInboxTabs,
    /** Summaries at the top of a mail; false = only after a tap on "Summarize". */
    val mailSummaries: Boolean = true,
    /** Keys of the smart mailboxes hidden on the Mailboxes page (its Edit mode). */
    val hiddenMailboxes: Set<String> = emptySet(),
)

class SettingsStore(private val store: DataStore<Preferences>) {
    private object Keys {
        val theme = stringPreferencesKey("theme_mode")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val keyColor = intPreferencesKey("theme_key_color")
        val pureBlack = booleanPreferencesKey("theme_pure_black")
        val blur = booleanPreferencesKey("theme_blur")
        val notifications = booleanPreferencesKey("notifications")
        val remoteImages = booleanPreferencesKey("load_remote_images")
        val mailCategories = booleanPreferencesKey("mail_categories")
        val inboxTabs = stringPreferencesKey("inbox_tabs")
        val mailSummaries = booleanPreferencesKey("mail_summaries")
        val hiddenMailboxes = stringSetPreferencesKey("hidden_mailboxes")
        val notificationPrompted = booleanPreferencesKey("notification_prompted")
    }

    val settings: Flow<AppSettings> =
        store.data
            .map { p ->
                val d = AppSettings()
                AppSettings(
                    themeMode = p[Keys.theme]?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } } ?: d.themeMode,
                    dynamicColor = p[Keys.dynamic] ?: d.dynamicColor,
                    keyColor = p[Keys.keyColor] ?: d.keyColor,
                    pureBlack = p[Keys.pureBlack] ?: d.pureBlack,
                    blur = p[Keys.blur] ?: d.blur,
                    notifications = p[Keys.notifications] ?: d.notifications,
                    loadRemoteImages = p[Keys.remoteImages] ?: d.loadRemoteImages,
                    mailCategories = p[Keys.mailCategories] ?: d.mailCategories,
                    inboxTabs = decodeInboxTabs(p[Keys.inboxTabs]),
                    mailSummaries = p[Keys.mailSummaries] ?: d.mailSummaries,
                    hiddenMailboxes = p[Keys.hiddenMailboxes] ?: d.hiddenMailboxes,
                )
            }.distinctUntilChanged()

    suspend fun setThemeMode(value: ThemeMode) = store.edit { it[Keys.theme] = value.name }

    suspend fun setDynamicColor(value: Boolean) = store.edit { it[Keys.dynamic] = value }

    suspend fun setKeyColor(value: Int) = store.edit { it[Keys.keyColor] = value }

    suspend fun setPureBlack(value: Boolean) = store.edit { it[Keys.pureBlack] = value }

    suspend fun setBlur(value: Boolean) = store.edit { it[Keys.blur] = value }

    suspend fun setNotifications(value: Boolean) = store.edit { it[Keys.notifications] = value }

    suspend fun setLoadRemoteImages(value: Boolean) = store.edit { it[Keys.remoteImages] = value }

    suspend fun setMailCategories(value: Boolean) = store.edit { it[Keys.mailCategories] = value }

    /** Null: back to the defaults. */
    suspend fun setInboxTabs(value: List<InboxTabSpec>?) {
        store.edit { if (value == null) it.remove(Keys.inboxTabs) else it[Keys.inboxTabs] = encodeInboxTabs(value) }
    }

    // Unit, not the edited Preferences: callers would need DataStore on their classpath.
    suspend fun setMailSummaries(value: Boolean) {
        store.edit { it[Keys.mailSummaries] = value }
    }

    suspend fun setHiddenMailboxes(value: Set<String>) = store.edit { it[Keys.hiddenMailboxes] = value }

    /** Whether the one-time POST_NOTIFICATIONS prompt after sign-in was already shown (never nag). */
    suspend fun notificationPromptShown(): Boolean = store.data.first()[Keys.notificationPrompted] ?: false

    suspend fun markNotificationPromptShown() = store.edit { it[Keys.notificationPrompted] = true }
}

package app.damail.android.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.feature.settings.language.AppLanguage
import app.damail.android.feature.settings.language.LanguageSetting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Who is signed in, for the header of the settings tab. [host] is the instance without scheme. */
data class AccountInfo(val username: String, val host: String)

data class SettingsUiState(
    val account: AccountInfo? = null,
    val themeMode: ThemeMode = ThemeMode.System,
    /** The inbox is split into tabs. */
    val mailCategories: Boolean = true,
    val notifications: Boolean = true,
    val language: AppLanguage = AppLanguage.System,
    /** Android 13+: the language is chosen in the app; older versions follow the system. */
    val perAppLanguage: Boolean = true,
)

/**
 * `https://mail.example.com/damail/` → `mail.example.com/damail`; keeps a non-default port. Falls back to the input.
 */
fun displayHost(serverUrl: String): String {
    val url = serverUrl.toHttpUrlOrNull() ?: return serverUrl
    val port = if (url.port == okhttp3.HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
    return url.host + port + url.encodedPath.trimEnd('/')
}

private fun accountOf(session: SessionState): AccountInfo? =
    (session as? SessionState.SignedIn)?.session?.let { AccountInfo(it.username, displayHost(it.serverUrl)) }

class SettingsViewModel(
    sessions: Flow<SessionState>,
    settings: Flow<AppSettings>,
    private val language: LanguageSetting,
    private val signOutAction: suspend () -> Unit,
    /** Outlives this screen: signing out must finish even if the tab is left. */
    private val appScope: CoroutineScope,
) : ViewModel() {
    val state: StateFlow<SettingsUiState> =
        combine(sessions, settings, language.current) { session, prefs, lang ->
            SettingsUiState(
                account = accountOf(session),
                themeMode = prefs.themeMode,
                mailCategories = prefs.mailCategories,
                notifications = prefs.notifications,
                language = lang,
                perAppLanguage = language.perApp,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            // The account is known at once when the session is a state flow: a card that appears a frame later is inserted
            // above the list's first item, and the list then stays scrolled one card down under the top bar.
            SettingsUiState(
                account = ((sessions as? StateFlow<*>)?.value as? SessionState)?.let(::accountOf),
                language = language.current.value,
                perAppLanguage = language.perApp,
            ),
        )

    /** The language may have been changed in the system settings meanwhile. */
    fun refreshLanguage() = language.refresh()

    /** Local sign-out (ADR 0005). Background work and notifications stop when the session flips to signed-out. */
    fun signOut() {
        appScope.launch { signOutAction() }
    }
}

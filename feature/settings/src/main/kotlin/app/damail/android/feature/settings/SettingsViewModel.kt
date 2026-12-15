package app.damail.android.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.feature.settings.language.AppLanguage
import app.damail.android.feature.settings.language.AppLanguageController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Who is signed in, for the header of the settings tab. [host] is the instance without scheme. */
data class AccountInfo(val username: String, val host: String)

data class SettingsUiState(
    val account: AccountInfo? = null,
    val themeMode: ThemeMode = ThemeMode.System,
    val notifications: Boolean = true,
    val language: AppLanguage = AppLanguage.System,
    /** Android 13+: the language is chosen in the app; older versions follow the system. */
    val perAppLanguage: Boolean = true,
    /** The account language could not be saved on the server (the app language still changed). */
    val localeSaveFailed: Boolean = false,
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
    private val language: AppLanguageController,
    private val serverLocale: ServerLocaleSetter,
    private val signOutAction: suspend () -> Unit,
    /** Outlives this screen: signing out and syncing the language must finish even if the tab is left. */
    private val appScope: CoroutineScope,
    ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val currentLanguage = MutableStateFlow(AppLanguage.System)
    private val localeSaveFailed = MutableStateFlow(false)

    val state: StateFlow<SettingsUiState> =
        combine(sessions, settings, currentLanguage, localeSaveFailed) { session, prefs, lang, failed ->
            SettingsUiState(
                account = accountOf(session),
                themeMode = prefs.themeMode,
                notifications = prefs.notifications,
                language = lang,
                perAppLanguage = language.perApp,
                localeSaveFailed = failed,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            // The account is known at once when the session is a state flow: a card that appears a frame later is inserted
            // above the list's first item, and the list then stays scrolled one card down under the top bar.
            SettingsUiState(
                account = ((sessions as? StateFlow<*>)?.value as? SessionState)?.let(::accountOf),
                perAppLanguage = language.perApp,
            ),
        )

    init {
        viewModelScope.launch(ioDispatcher) { currentLanguage.value = language.current() }
    }

    /**
     * Changes the app language right away (the activity recreates), then saves it to the account so
     * server-generated notifications, reports and AI answers follow.
     */
    fun setLanguage(choice: AppLanguage) {
        if (choice == currentLanguage.value) return
        currentLanguage.value = choice
        language.apply(choice)
        val locale = choice.serverLocale(language.systemLocale())
        appScope.launch {
            try {
                serverLocale.set(locale)
            } catch (_: app.damail.android.core.network.DamailException) {
                localeSaveFailed.update { true }
            }
        }
    }

    fun consumeLocaleSaveFailed() {
        localeSaveFailed.value = false
    }

    /** Local sign-out (ADR 0005). Background work and notifications stop when the session flips to signed-out. */
    fun signOut() {
        appScope.launch { signOutAction() }
    }
}

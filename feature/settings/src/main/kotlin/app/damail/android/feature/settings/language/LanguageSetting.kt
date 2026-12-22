package app.damail.android.feature.settings.language

import app.damail.android.core.data.AppGraph
import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.ServerLocaleSetter
import app.damail.android.feature.settings.settingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The app language as state shared by the settings tab (which shows it) and the language page (which changes it).
 * [scope] outlives both: saving the language to the account must finish even if the page is left.
 */
class LanguageSetting(
    private val controller: AppLanguageController,
    private val serverLocale: ServerLocaleSetter,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _current = MutableStateFlow(AppLanguage.System)
    val current: StateFlow<AppLanguage> = _current.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)

    /** The account language could not be saved on the server (the app language still changed). */
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    /** Android 13+: the language is chosen in the app; older versions follow the system. */
    val perApp: Boolean get() = controller.perApp

    /** Reads the platform's value: at the start, and after the user may have changed it in the system settings. */
    fun refresh() {
        scope.launch(ioDispatcher) { _current.value = controller.current() }
    }

    /**
     * Changes the app language right away (the activity recreates), then saves it to the account so
     * server-generated notifications, reports and AI answers follow.
     */
    fun choose(choice: AppLanguage) {
        if (choice == _current.value) return
        _current.value = choice
        controller.apply(choice)
        val locale = choice.serverLocale(controller.systemLocale())
        scope.launch {
            try {
                serverLocale.set(locale)
            } catch (_: DamailException) {
                _saveFailed.value = true
            }
        }
    }

    /** True once per failure: two pages may be watching, one of them says it. */
    fun takeSaveFailed(): Boolean = _saveFailed.compareAndSet(expect = true, update = false)
}

fun AppGraph.languageSetting(): LanguageSetting {
    val repository = settingsRepository()
    return singleton { LanguageSetting(PlatformAppLanguageController(it.context), repository, it.appScope) }
}

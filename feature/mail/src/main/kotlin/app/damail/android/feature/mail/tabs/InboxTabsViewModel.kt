package app.damail.android.feature.mail.tabs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.settings.DefaultInboxTabs
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.MAX_INBOX_TABS
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.MailRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [nav] names and colors the categories and labels; it comes from the cache first, so the page works offline. */
internal data class InboxTabsUiState(val enabled: Boolean, val tabs: List<InboxTabSpec>, val nav: MailNav) {
    val canAdd: Boolean get() = tabs.size < MAX_INBOX_TABS
    val isDefault: Boolean get() = tabs == DefaultInboxTabs
}

/** The tabs over the inbox: on or off, their order, back to the defaults (ADR 0029). */
internal class InboxTabsViewModel(
    repo: MailRepository,
    private val settings: SettingsStore,
    /** Outlives the page: a change made right before going back is stored as well. */
    private val appScope: CoroutineScope,
) : ViewModel() {
    /** Null until the settings are read. */
    val state: StateFlow<InboxTabsUiState?> =
        combine(settings.settings, repo.nav) { s, nav -> InboxTabsUiState(s.mailCategories, s.inboxTabs, nav) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    init {
        viewModelScope.launch { repo.loadNames() }
    }

    fun setEnabled(enabled: Boolean) {
        appScope.launch { settings.setMailCategories(enabled) }
    }

    fun reorder(ids: List<String>) {
        val tabs = state.value?.tabs ?: return
        // Tabs [ids] does not know keep their place at the end.
        appScope.launch { settings.storeTabs(tabs.sortedBy { tab -> ids.indexOf(tab.id).takeIf { it >= 0 } ?: ids.size }) }
    }

    fun restoreDefaults() {
        appScope.launch { settings.setInboxTabs(null) }
    }
}

internal const val STOP_TIMEOUT_MILLIS = 5_000L
private const val NAV_MIN_AGE_MILLIS = 10_000L

/** Categories and labels: what the phone has at once, then what the server says. */
internal suspend fun MailRepository.loadNames() {
    loadCachedNav()
    refreshNav(minAgeMillis = NAV_MIN_AGE_MILLIS)
}

/** Tabs like the defaults are not stored, so they stay the defaults of later versions too. */
internal suspend fun SettingsStore.storeTabs(tabs: List<InboxTabSpec>) = setInboxTabs(tabs.takeIf { it != DefaultInboxTabs })

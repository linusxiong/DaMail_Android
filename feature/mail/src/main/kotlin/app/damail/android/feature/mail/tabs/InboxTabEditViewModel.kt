package app.damail.android.feature.mail.tabs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.data.settings.InboxTabColor
import app.damail.android.core.data.settings.InboxTabIcon
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.data.settings.MAX_INBOX_TABS
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.data.settings.withTab
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.MailRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

/** [others]: the tabs besides this one, as they were when the page opened. They name who has a category or label now. */
internal data class InboxTabEditState(val tab: InboxTabSpec, val others: List<InboxTabSpec>, val isNew: Boolean, val nav: MailNav) {
    /** Something typed or picked in a new tab that going back would lose. */
    val hasContent: Boolean get() = isNew && (tab.name != null || !tab.isEmpty)
    val canFinish: Boolean get() = isNew && tab.name != null && !tab.isEmpty && others.size < MAX_INBOX_TABS

    fun ownerOfCategory(key: String): InboxTabSpec? = others.firstOrNull { key in it.categories }

    fun ownerOfLabel(id: Long): InboxTabSpec? = others.firstOrNull { id in it.labels }
}

internal val InboxTabSpec.isEmpty: Boolean get() = categories.isEmpty() && labels.isEmpty()

/**
 * One tab over the inbox. An existing one is stored with every change; a new one ([id] is null) with [finish]. Changes are
 * always made to the tabs as they were when the page opened: a category taken from another tab goes back there when it is
 * unchecked again.
 */
internal class InboxTabEditViewModel(
    private val id: String?,
    repo: MailRepository,
    private val settings: SettingsStore,
    /** Outlives the page: a change made right before going back is stored as well. */
    appScope: CoroutineScope,
) : ViewModel() {
    private data class Draft(val before: List<InboxTabSpec>, val original: InboxTabSpec, val tab: InboxTabSpec)

    private val draft = MutableStateFlow<Draft?>(null)
    private val _missing = MutableStateFlow(false)
    private val saves = Channel<List<InboxTabSpec>>(Channel.CONFLATED)

    /** There is no such tab any more: nothing to edit. */
    val missing: StateFlow<Boolean> = _missing.asStateFlow()

    /** Null until the settings are read. */
    val state: StateFlow<InboxTabEditState?> =
        combine(draft, repo.nav) { d, nav ->
            d?.let { InboxTabEditState(it.tab, it.before.filter { tab -> tab.id != it.tab.id }, isNew = id == null, nav) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    init {
        // One writer, so quick changes are stored in their order; it ends once the page is gone and the last one is stored.
        appScope.launch { for (tabs in saves) settings.storeTabs(tabs) }
        viewModelScope.launch {
            val tabs = settings.settings.first().inboxTabs
            val tab = if (id == null) newTab(tabs) else tabs.firstOrNull { it.id == id }
            if (tab == null) _missing.value = true else draft.value = Draft(tabs, tab, tab)
        }
        viewModelScope.launch { repo.loadNames() }
    }

    /**
     * [builtIn]: the translated name of a default tab, empty for others. Typing just that stores no name, so the tab keeps
     * following the language. An empty field is no name either: the tab goes back to the one it had.
     */
    fun setName(text: String, builtIn: String) = change { original ->
        val name = text.trim()
        copy(
            name =
            when {
                name.isEmpty() -> if (builtIn.isEmpty()) original.name else null
                name == builtIn -> null
                else -> name
            },
        )
    }

    fun setIcon(icon: InboxTabIcon) = change { copy(icon = icon) }

    fun setColor(color: InboxTabColor) = change { copy(color = color) }

    fun setCategory(key: String, on: Boolean) = change { copy(categories = if (on) categories + key else categories - key) }

    fun setLabel(id: Long, on: Boolean) = change { copy(labels = if (on) labels + id else labels - id) }

    /** Adds the new tab behind the others. False: it is not complete yet, or this was the second tap. */
    fun finish(): Boolean {
        val d = draft.value ?: return false
        return InboxTabEditState(d.tab, d.before, isNew = id == null, MailNav()).canFinish && saveLast(d.before.withTab(d.tab))
    }

    /** False: this was the second tap. */
    fun delete(): Boolean {
        val d = draft.value ?: return false
        return saveLast(d.before.filter { it.id != d.tab.id })
    }

    private fun saveLast(tabs: List<InboxTabSpec>): Boolean = saves.trySend(tabs).isSuccess.also { saves.close() }

    private fun change(block: InboxTabSpec.(original: InboxTabSpec) -> InboxTabSpec) {
        val d = draft.value ?: return
        val tab = d.tab.block(d.original)
        if (tab == d.tab) return
        draft.value = d.copy(tab = tab)
        if (id != null) saves.trySend(d.before.withTab(tab))
    }

    override fun onCleared() {
        saves.close()
    }

    private fun newTab(others: List<InboxTabSpec>): InboxTabSpec {
        // A color of its own; blue is "Primary".
        val used = others.mapTo(HashSet()) { it.color } + InboxTabColor.Blue
        return InboxTabSpec(
            id = UUID.randomUUID().toString(),
            color =
            InboxTabColor.entries.firstOrNull { it !in used } ?: InboxTabColor.Blue,
        )
    }
}

package app.damail.android.feature.assistant

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import app.damail.android.core.data.AppGraph
import app.damail.android.core.model.AssistantEffort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The model and thinking effort chosen in the chat, remembered across launches (the web keeps them in localStorage). */
interface AssistantPreferences {
    val selection: Flow<ModelSelection>

    suspend fun save(selection: ModelSelection)
}

class DataStoreAssistantPreferences(private val store: DataStore<Preferences>) : AssistantPreferences {
    override val selection: Flow<ModelSelection> =
        store.data
            .map {
                ModelSelection(
                    channelId = it[CHANNEL],
                    model = it[MODEL],
                    effort = AssistantEffort.fromWire(it[EFFORT]),
                )
            }.distinctUntilChanged()

    override suspend fun save(selection: ModelSelection) {
        store.edit {
            it.putOrRemove(CHANNEL, selection.channelId)
            it.putOrRemove(MODEL, selection.model)
            it.putOrRemove(EFFORT, selection.effort?.wire)
        }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.putOrRemove(key: Preferences.Key<String>, value: String?) {
        if (value == null) remove(key) else this[key] = value
    }

    private companion object {
        val CHANNEL = stringPreferencesKey("channel_id")
        val MODEL = stringPreferencesKey("model")
        val EFFORT = stringPreferencesKey("effort")
    }
}

fun AppGraph.assistantPreferences(): AssistantPreferences = singleton<AssistantPreferences> {
    DataStoreAssistantPreferences(
        PreferenceDataStoreFactory.create(scope = it.appScope) {
            it.context.preferencesDataStoreFile("assistant")
        },
    )
}

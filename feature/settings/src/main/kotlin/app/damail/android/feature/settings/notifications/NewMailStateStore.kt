package app.damail.android.feature.settings.notifications

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Persistence for the background check's baseline. One instance per signed-in user (see [NewMailChecker]). */
interface NewMailStates {
    /** Null when nothing was recorded for [user] yet (first check, another user, or after [clear]). */
    suspend fun load(user: String): NewMailState?

    suspend fun save(user: String, state: NewMailState, checkedAtMillis: Long)

    suspend fun clear()

    /** Epoch millis of the last completed check, for the notification settings screen. */
    val lastCheckedAt: Flow<Long?>
}

/** DataStore-backed [NewMailStates]; the file is private and excluded from backups with the rest of the app data. */
class NewMailStateStore(private val store: DataStore<Preferences>) : NewMailStates {
    private object Keys {
        val user = stringPreferencesKey("user")
        val watermark = longPreferencesKey("watermark")
        val notified = stringPreferencesKey("notified")
        val checkedAt = longPreferencesKey("checked_at")
    }

    private val listSerializer = ListSerializer(String.serializer())

    override suspend fun load(user: String): NewMailState? {
        val prefs = store.data.first()
        if (prefs[Keys.user] != user) return null
        val watermark = prefs[Keys.watermark] ?: return null
        val notified = prefs[Keys.notified]?.let { runCatching { Json.decodeFromString(listSerializer, it) }.getOrNull() }.orEmpty()
        return NewMailState(watermark, notified)
    }

    override suspend fun save(user: String, state: NewMailState, checkedAtMillis: Long) {
        store.edit {
            it[Keys.user] = user
            it[Keys.watermark] = state.watermark
            it[Keys.notified] = Json.encodeToString(listSerializer, state.notified)
            it[Keys.checkedAt] = checkedAtMillis
        }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }

    override val lastCheckedAt: Flow<Long?> = store.data.map { it[Keys.checkedAt] }.distinctUntilChanged()
}

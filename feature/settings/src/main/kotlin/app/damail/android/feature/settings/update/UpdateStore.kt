package app.damail.android.feature.settings.update

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the updater remembers between starts. */
interface UpdatePrefs {
    /** The user's choice; null until they touch the switch (the default then depends on how the app was installed). */
    val autoCheck: Flow<Boolean?>

    suspend fun setAutoCheck(on: Boolean)

    /** The last successful check: when, and the newest release it found (null: none listed). */
    suspend fun lastCheck(): Pair<Long, AppRelease?>?

    suspend fun saveCheck(at: Long, release: AppRelease?)

    /** Version code whose "new version" dialog the user closed; it is not shown again for that version. */
    suspend fun dismissed(): Long?

    suspend fun setDismissed(versionCode: Long)
}

/** DataStore-backed [UpdatePrefs]: a private file, one instance (see `AppGraph.appUpdater`). */
class UpdateStore(private val store: DataStore<Preferences>) : UpdatePrefs {
    private object Keys {
        val auto = booleanPreferencesKey("auto")
        val checkedAt = longPreferencesKey("checked_at")
        val release = stringPreferencesKey("release")
        val dismissed = longPreferencesKey("dismissed")
    }

    private val json = Json { ignoreUnknownKeys = true }

    override val autoCheck: Flow<Boolean?> = store.data.map { it[Keys.auto] }

    override suspend fun setAutoCheck(on: Boolean) {
        store.edit { it[Keys.auto] = on }
    }

    override suspend fun lastCheck(): Pair<Long, AppRelease?>? {
        val prefs = store.data.first()
        val at = prefs[Keys.checkedAt] ?: return null
        val release =
            prefs[Keys.release]?.let {
                try {
                    json.decodeFromString(AppRelease.serializer(), it)
                } catch (_: SerializationException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        return at to release
    }

    override suspend fun saveCheck(at: Long, release: AppRelease?) {
        store.edit {
            it[Keys.checkedAt] = at
            if (release == null) it.remove(Keys.release) else it[Keys.release] = json.encodeToString(AppRelease.serializer(), release)
        }
    }

    override suspend fun dismissed(): Long? = store.data.first()[Keys.dismissed]

    override suspend fun setDismissed(versionCode: Long) {
        store.edit { it[Keys.dismissed] = versionCode }
    }
}

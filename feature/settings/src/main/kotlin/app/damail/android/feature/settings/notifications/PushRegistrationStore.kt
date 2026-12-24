package app.damail.android.feature.settings.notifications

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

/**
 * DataStore-backed [PushRegistrations]: the channel this install created and a digest of what it holds. A private
 * file, excluded from backups with the rest of the app data (a restored channel id would point at nothing).
 * One instance per file, see `AppGraph.pushRegistrations`.
 */
class PushRegistrationStore(private val store: DataStore<Preferences>) : PushRegistrations {
    private object Keys {
        val user = stringPreferencesKey("user")
        val channel = longPreferencesKey("channel")
        val digest = stringPreferencesKey("digest")
        val distributor = stringPreferencesKey("distributor")
    }

    override suspend fun load(): PushRegistration? {
        val prefs = store.data.first()
        val user = prefs[Keys.user] ?: return null
        val channel = prefs[Keys.channel] ?: return null
        val digest = prefs[Keys.digest] ?: return null
        return PushRegistration(user, channel, digest, prefs[Keys.distributor])
    }

    override suspend fun save(registration: PushRegistration) {
        store.edit {
            it[Keys.user] = registration.userKey
            it[Keys.channel] = registration.channelId
            it[Keys.digest] = registration.digest
            registration.distributor.let { name -> if (name != null) it[Keys.distributor] = name else it.remove(Keys.distributor) }
        }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }
}

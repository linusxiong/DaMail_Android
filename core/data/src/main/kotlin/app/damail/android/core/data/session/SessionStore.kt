package app.damail.android.core.data.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.damail.android.core.network.CookiePersistence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Who is signed in to which instance. The session secret itself is the cookie. */
data class Session(val serverUrl: String, val userId: Long, val username: String)

/**
 * Session + cookies in a private DataStore file. Excluded from backups (see app's
 * data_extraction_rules.xml): a restored session on another device must not work.
 */
class SessionStore(private val store: DataStore<Preferences>, private val scope: CoroutineScope) : CookiePersistence {
    private object Keys {
        val server = stringPreferencesKey("server_url")
        val userId = longPreferencesKey("user_id")
        val username = stringPreferencesKey("username")
        val cookies = stringPreferencesKey("cookies")

        /** Last server URL / username, kept after sign-out to prefill the sign-in form. */
        val lastServer = stringPreferencesKey("last_server_url")
        val lastUsername = stringPreferencesKey("last_username")
    }

    val session =
        store.data.map { p ->
            val server = p[Keys.server]
            val id = p[Keys.userId]
            val name = p[Keys.username]
            if (server != null && id != null && name != null) Session(server, id, name) else null
        }

    val lastSignIn = store.data.map { p -> (p[Keys.lastServer] ?: "") to (p[Keys.lastUsername] ?: "") }

    suspend fun current(): Session? = session.first()

    suspend fun save(session: Session) {
        store.edit {
            it[Keys.server] = session.serverUrl
            it[Keys.userId] = session.userId
            it[Keys.username] = session.username
            it[Keys.lastServer] = session.serverUrl
            it[Keys.lastUsername] = session.username
        }
    }

    suspend fun clearSession() {
        store.edit {
            it.remove(Keys.server)
            it.remove(Keys.userId)
            it.remove(Keys.username)
            it.remove(Keys.cookies)
        }
    }

    override fun load(): List<Cookie> {
        val raw = runBlocking { store.data.first()[Keys.cookies] } ?: return emptyList()
        return raw.lineSequence().mapNotNull(::decodeCookie).toList()
    }

    override fun save(cookies: List<Cookie>) {
        val raw = cookies.joinToString("\n", transform = ::encodeCookie)
        scope.launch { store.edit { it[Keys.cookies] = raw } }
    }

    // Cookie.toString() is Set-Cookie syntax; parse it back against its own domain.
    private fun encodeCookie(c: Cookie) = "${if (c.secure) "https" else "http"}://${c.domain}${c.path}\t$c"

    private fun decodeCookie(line: String): Cookie? {
        val (origin, header) = line.split('\t', limit = 2).takeIf { it.size == 2 } ?: return null
        val url = origin.toHttpUrlOrNull() ?: return null
        return Cookie.parse(url, header)
    }
}

package app.damail.android.core.data.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.damail.android.core.network.CookiePersistence
import app.damail.android.core.network.ServiceToken
import app.damail.android.core.network.ServiceTokenPersistence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Who is signed in to which instance. The session secret itself is the cookie. */
data class Session(val serverUrl: String, val userId: Long, val username: String)

/**
 * Session + cookies (the DaMail session and the access gate's) + the gate's service token in a private
 * DataStore file. Excluded from backups (see app's data_extraction_rules.xml): a restored session on
 * another device must not work.
 */
class SessionStore(private val store: DataStore<Preferences>, private val scope: CoroutineScope) :
    CookiePersistence,
    ServiceTokenPersistence {
    private object Keys {
        val server = stringPreferencesKey("server_url")
        val userId = longPreferencesKey("user_id")
        val username = stringPreferencesKey("username")
        val cookies = stringPreferencesKey("cookies")

        /** Last server URL / username, kept after sign-out to prefill the sign-in form. */
        val lastServer = stringPreferencesKey("last_server_url")
        val lastUsername = stringPreferencesKey("last_username")

        /** Cloudflare Access service token: origin, client id and secret, tab separated. Cleared on sign-out. */
        val gateToken = stringPreferencesKey("gate_service_token")

        /** The client id is an identifier, not a secret: kept after sign-out to prefill the gate step. */
        val lastGateClientId = stringPreferencesKey("last_gate_client_id")
    }

    /**
     * Writes happen one after the other, in the order they were asked for: the lock is fair, and [writeLater] gets in line before
     * it returns. Launched on their own they overtook each other, and an old token or cookie stayed on disk, even after signing out.
     */
    private val line = Mutex()

    private suspend fun write(change: (MutablePreferences) -> Unit) {
        line.withLock { store.edit { change(it) } }
    }

    private fun writeLater(change: (MutablePreferences) -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { write(change) }
    }

    val session =
        store.data.map { p ->
            val server = p[Keys.server]
            val id = p[Keys.userId]
            val name = p[Keys.username]
            if (server != null && id != null && name != null) Session(server, id, name) else null
        }

    val lastSignIn = store.data.map { p -> (p[Keys.lastServer] ?: "") to (p[Keys.lastUsername] ?: "") }

    val lastGateClientId = store.data.map { p -> p[Keys.lastGateClientId] ?: "" }

    suspend fun current(): Session? = session.first()

    suspend fun saveLastGateClientId(clientId: String) {
        write { it[Keys.lastGateClientId] = clientId }
    }

    suspend fun save(session: Session) {
        write {
            it[Keys.server] = session.serverUrl
            it[Keys.userId] = session.userId
            it[Keys.username] = session.username
            it[Keys.lastServer] = session.serverUrl
            it[Keys.lastUsername] = session.username
        }
    }

    /**
     * Forgets who is signed in. With [keepGate] the access gate's cookies and service token stay (the server
     * ended our session, the gate has not): the next sign-in at the same server passes the gate right away.
     */
    suspend fun clearSession(keepGate: Boolean = false) {
        write {
            it.remove(Keys.server)
            it.remove(Keys.userId)
            it.remove(Keys.username)
            if (!keepGate) {
                it.remove(Keys.cookies)
                it.remove(Keys.gateToken)
            }
        }
    }

    override fun loadToken(): ServiceToken? {
        val raw = runBlocking { store.data.first()[Keys.gateToken] } ?: return null
        val parts = raw.split('\t')
        return if (parts.size == 3) ServiceToken(parts[0], parts[1], parts[2]) else null
    }

    override fun saveToken(token: ServiceToken?) = writeLater {
        if (token == null) {
            it.remove(Keys.gateToken)
        } else {
            it[Keys.gateToken] = "${token.origin}\t${token.clientId}\t${token.clientSecret}"
        }
    }

    override fun load(): List<Cookie> {
        val raw = runBlocking { store.data.first()[Keys.cookies] } ?: return emptyList()
        return raw.lineSequence().mapNotNull(::decodeCookie).toList()
    }

    override fun save(cookies: List<Cookie>) {
        val raw = cookies.joinToString("\n", transform = ::encodeCookie)
        writeLater { it[Keys.cookies] = raw }
    }

    // Cookie.toString() is Set-Cookie syntax; parse it back against its own domain.
    private fun encodeCookie(c: Cookie) = "${if (c.secure) "https" else "http"}://${c.domain}${c.path}\t$c"

    private fun decodeCookie(line: String): Cookie? {
        val (origin, header) = line.split('\t', limit = 2).takeIf { it.size == 2 } ?: return null
        val url = origin.toHttpUrlOrNull() ?: return null
        return Cookie.parse(url, header)
    }
}

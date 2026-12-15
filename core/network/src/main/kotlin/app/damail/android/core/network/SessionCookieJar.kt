package app.damail.android.core.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Persists cookies across process restarts. Implemented in core:data. */
interface CookiePersistence {
    /** Called once, off the main thread, before the first request. */
    fun load(): List<Cookie>

    /** Called with the full current set whenever it changes. Must not block. */
    fun save(cookies: List<Cookie>)
}

/**
 * Keeps the cookies for the DaMail instance: the session cookie (`dm_session`) and whatever an access gate in
 * front of it handed out (Cloudflare's `CF_Authorization`, `CF_Binding`, …). They are stored and sent for the
 * instance's host only ([serverHost]); signing in to another instance starts from a clean slate.
 */
class SessionCookieJar(private val persistence: CookiePersistence, private val serverHost: () -> String? = { null }) : CookieJar {
    private val lock = Any()
    private var cookies: MutableList<Cookie>? = null

    private fun all(): MutableList<Cookie> = cookies ?: persistence.load().toMutableList().also { cookies = it }

    /** With no [serverHost] configured (tests) every host is in scope. */
    private fun inScope(url: HttpUrl): Boolean = serverHost()?.equals(url.host, ignoreCase = true) ?: true

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty() || !inScope(url)) return
        store(cookies)
    }

    private fun store(incoming: List<Cookie>) {
        val snapshot =
            synchronized(lock) {
                val list = all()
                list.removeAll { old -> incoming.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
                list += incoming.filter { it.expiresAt > System.currentTimeMillis() }
                list.toList()
            }
        persistence.save(snapshot)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!inScope(url)) return emptyList()
        val now = System.currentTimeMillis()
        return synchronized(lock) { all().filter { it.expiresAt > now && it.matches(url) } }
    }

    /** Stores cookies the user earned in the gate's browser sign-in (see [GateCookies]). */
    fun importGateCookies(incoming: List<Cookie>) = store(incoming)

    fun hasSession(): Boolean = synchronized(lock) { all().any { it.name == SESSION_COOKIE && it.expiresAt > System.currentTimeMillis() } }

    /** True when cookies other than the DaMail session are held, i.e. the gate gave us something. */
    fun hasGateCookies(): Boolean = synchronized(lock) {
        all().any { it.name != SESSION_COOKIE && it.expiresAt > System.currentTimeMillis() }
    }

    /** Forget only the DaMail session; the gate cookies stay (a fresh sign-in at the same server needs them). */
    fun clearSession() = retain { it.name != SESSION_COOKIE }

    /** Forget only what the gate gave us; the DaMail session stays. */
    fun clearGate() = retain { it.name == SESSION_COOKIE }

    fun clear() = retain { false }

    private fun retain(keep: (Cookie) -> Boolean) {
        val snapshot =
            synchronized(lock) {
                cookies = all().filter(keep).toMutableList()
                cookies.orEmpty().toList()
            }
        persistence.save(snapshot)
    }

    companion object {
        const val SESSION_COOKIE = "dm_session"
    }
}

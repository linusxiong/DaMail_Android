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
 * Keeps the DaMail session cookie (`dm_session`). Only cookies for the current instance's host are
 * stored, so signing in to another instance replaces them.
 */
class SessionCookieJar(private val persistence: CookiePersistence) : CookieJar {
    private val lock = Any()
    private var cookies: MutableList<Cookie>? = null

    private fun all(): MutableList<Cookie> = cookies ?: persistence.load().toMutableList().also { cookies = it }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val snapshot =
            synchronized(lock) {
                val list = all()
                list.removeAll { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
                list += cookies.filter { it.expiresAt > System.currentTimeMillis() }
                list.toList()
            }
        persistence.save(snapshot)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        val now = System.currentTimeMillis()
        all().filter { it.expiresAt > now && it.matches(url) }
    }

    fun hasSession(): Boolean = synchronized(lock) { all().any { it.name == SESSION_COOKIE && it.expiresAt > System.currentTimeMillis() } }

    fun clear() {
        synchronized(lock) { cookies = mutableListOf() }
        persistence.save(emptyList())
    }

    companion object {
        const val SESSION_COOKIE = "dm_session"
    }
}

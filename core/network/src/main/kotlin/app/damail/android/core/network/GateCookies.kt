package app.damail.android.core.network

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Cookie
import okhttp3.HttpUrl
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Turns what the system cookie store (`CookieManager.getCookie`) reports after the user signed in at an access gate
 * into OkHttp cookies for the server origin.
 *
 * `getCookie` only returns `name=value` pairs, no attributes, so everything is rebuilt for the server host alone:
 * host-only (never sent to a parent domain or a sibling), path `/`, `Secure` on https. The expiry comes from the
 * token itself when a cookie is a JWT (Cloudflare's `CF_Authorization` is), otherwise [DEFAULT_LIFETIME_DAYS] days;
 * either way the gate has the last word: a cookie it no longer accepts is detected on the next request ([GateDetector]).
 */
object GateCookies {
    const val DEFAULT_LIFETIME_DAYS = 30L

    fun fromCookieHeader(header: String?, origin: HttpUrl, now: Long = System.currentTimeMillis()): List<Cookie> {
        val pairs =
            header
                .orEmpty()
                .split(';')
                .mapNotNull { part ->
                    val i = part.indexOf('=')
                    if (i <= 0) return@mapNotNull null
                    part.substring(0, i).trim() to part.substring(i + 1).trim()
                }.filter { (name, _) -> name.isNotEmpty() && name != SessionCookieJar.SESSION_COOKIE }
        if (pairs.isEmpty()) return emptyList()
        val expiresAt =
            pairs.mapNotNull { (_, value) -> jwtExpiryMillis(value) }.minOrNull()
                ?: (now + TimeUnit.DAYS.toMillis(DEFAULT_LIFETIME_DAYS))
        return pairs.mapNotNull { (name, value) ->
            runCatching {
                Cookie
                    .Builder()
                    .name(name)
                    .value(value)
                    .hostOnlyDomain(origin.host)
                    .path("/")
                    .expiresAt(expiresAt)
                    .httpOnly()
                    .apply { if (origin.isHttps) secure() }
                    .build()
            }.getOrNull()
        }
    }

    /** The `exp` claim of a JWT, in milliseconds, or null when [value] is not a JWT with one. */
    fun jwtExpiryMillis(value: String): Long? {
        val parts = value.split('.')
        if (parts.size != 3) return null
        return runCatching {
            val payload = String(Base64.getUrlDecoder().decode(parts[1]))
            DamailJson.parseToJsonElement(payload).jsonObject["exp"]?.jsonPrimitive?.longOrNull?.times(1000)
        }.getOrNull()
    }
}

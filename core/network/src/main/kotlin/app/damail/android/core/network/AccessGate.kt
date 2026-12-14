package app.damail.android.core.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import java.net.ProtocolException

/** Who runs the gate in front of the server, as far as the response tells. Only Cloudflare Access has service tokens. */
enum class GateProvider { Cloudflare, Other, Unknown }

/** Why the gate stopped a request. */
enum class GateReason {
    /** No (valid) gate cookie: the user has to sign in at the gate again. */
    SignInRequired,

    /** A service token was sent and the gate still refused: wrong, disabled, expired or deleted. */
    TokenRejected,
}

/** What the gate answered. [host] is where it wanted us to go (the sign-in host), when it redirected. */
data class GateInfo(val reason: GateReason, val provider: GateProvider, val host: String?) {
    /** Service tokens only make sense for Cloudflare Access; an unrecognised gate may still be one. */
    val supportsServiceToken: Boolean get() = provider != GateProvider.Other
}

/**
 * Thrown inside OkHttp when a response from the server origin turns out to come from a gate.
 * It is a [ProtocolException] on purpose: OkHttp never retries those, so the call fails once and fast.
 * [apiCall] and the SSE sources turn it into [DamailException.Gated].
 */
class GateSignal(val info: GateInfo) : ProtocolException("access gate in front of the server (${info.reason})")

/** A Cloudflare Access service token. Bound to one origin: the secret is only ever sent there. */
data class ServiceToken(val origin: String, val clientId: String, val clientSecret: String) {
    // Never print the secret (logs, test failures, crash reports).
    override fun toString() = "ServiceToken(origin=$origin)"
}

/** Persists the [ServiceToken]. Implemented in core:data next to the session. */
interface ServiceTokenPersistence {
    /** Called once, off the main thread, before the first request. */
    fun loadToken(): ServiceToken?

    /** Called whenever the token changes (null clears it). Must not block. */
    fun saveToken(token: ServiceToken?)
}

/** `scheme://host:port`: the unit the gate credentials are scoped to. */
fun HttpUrl.originKey(): String = "$scheme://$host:$port"

/**
 * State of the gate in front of the server (Cloudflare Access, Authelia, Authentik, oauth2-proxy …):
 * the service token, and whether a request was recently stopped so the app can ask the user to verify again.
 * The cookies the gate hands out live in [SessionCookieJar], next to the DaMail session.
 */
class AccessGate(private val persistence: ServiceTokenPersistence? = null, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()

    @Volatile private var token: ServiceToken? = null

    @Volatile private var loaded = false
    private val _challenge = MutableStateFlow<GateInfo?>(null)
    private val _epoch = MutableStateFlow(0)

    @Volatile private var quietUntil = 0L

    /** The gate stopped a request and nobody has verified yet. The signed-in app shows its re-verify prompt for this. */
    val challenge: StateFlow<GateInfo?> = _challenge.asStateFlow()

    /** Increments every time access was restored; waiters (SSE) retry when it changes. */
    val epoch: StateFlow<Int> = _epoch.asStateFlow()

    fun serviceToken(): ServiceToken? {
        if (!loaded) {
            synchronized(lock) {
                if (!loaded) {
                    token = persistence?.loadToken()
                    loaded = true
                }
            }
        }
        return token
    }

    fun setServiceToken(value: ServiceToken?) {
        synchronized(lock) {
            token = value
            loaded = true
        }
        persistence?.saveToken(value)
    }

    /** Called by the network layer for every request a gate stopped. */
    internal fun report(info: GateInfo) {
        if (clock() < quietUntil) return
        _challenge.value = info
    }

    /** The user closed the prompt: stay quiet for a while instead of asking again on the very next failed request. */
    fun postpone() {
        quietUntil = clock() + QUIET_MILLIS
        _challenge.value = null
    }

    /** Access works again (verified in the browser, or a token was accepted). */
    fun restored() {
        quietUntil = 0L
        _challenge.value = null
        _epoch.value += 1
    }

    /** Forget a pending challenge without announcing a recovery (sign-out, new sign-in). */
    fun reset() {
        quietUntil = 0L
        _challenge.value = null
    }

    private companion object {
        const val QUIET_MILLIS = 2 * 60 * 1000L
    }
}

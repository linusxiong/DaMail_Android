package app.damail.android.core.data.session

import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.LoginRequest
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.GateCookies
import app.damail.android.core.network.GateInfo
import app.damail.android.core.network.ServerUrlSource
import app.damail.android.core.network.ServerUrls
import app.damail.android.core.network.ServiceToken
import app.damail.android.core.network.api.AuthApi
import app.damail.android.core.network.apiCall
import app.damail.android.core.network.originKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed interface SessionState {
    data object Loading : SessionState

    data object SignedOut : SessionState

    data class SignedIn(val session: Session) : SessionState
}

sealed interface SignInError {
    data object InvalidUrl : SignInError

    /** The URL answered, but not like a DaMail instance (or the instance is too old). */
    data object NotDamail : SignInError

    /** Instance has no admin yet; first-time setup happens on the web. */
    data object NeedsSetup : SignInError

    /** Wrong credentials, rate limit, etc. [message] is the server's localized text. */
    data class Rejected(val message: String?) : SignInError

    data class Network(val cause: Throwable) : SignInError

    /** An access gate (Cloudflare Access, SSO proxy …) in front of the server stopped the request. */
    data class Gated(val info: GateInfo) : SignInError
}

/** What asking a server "who are you?" found out (the server and gate steps of the setup wizard). */
sealed interface ServerProbe {
    /** DaMail answered: the address is right and nothing (or nothing any more) stands in the way. */
    data class Ready(val server: HttpUrl) : ServerProbe

    /** A gate answered instead of DaMail. */
    data class Gated(val server: HttpUrl, val info: GateInfo) : ServerProbe

    data class Failed(val error: SignInError) : ServerProbe
}

/**
 * What the setup wizard needs from the session layer (the seam its ViewModel is tested against): finding out what
 * stands at an address, getting past an access gate, and signing in.
 */
interface SetupFlow {
    /** Server URL and user name of the last sign-in, kept after sign-out to prefill the wizard. */
    val lastSignIn: Flow<Pair<String, String>>

    /** Client ID of the last service token (not a secret). */
    val lastGateClientId: Flow<String>

    suspend fun probe(server: String): ServerProbe

    suspend fun verifyWithServiceToken(clientId: String, clientSecret: String): ServerProbe

    suspend fun verifyWithGateCookies(cookieHeader: String?): ServerProbe

    suspend fun signIn(server: String, username: String, password: String): SignInError?

    /** The server whose gate is being passed (the wizard's, or the signed-in one when re-verifying). */
    fun gateTarget(): HttpUrl?
}

/**
 * Sign-in state. Signing out is local only (ADR 0005): it forgets this device's cookie and cache
 * but does not call the server's logout, which would sign out every device including the web.
 *
 * Also owns the setup steps that come before the account sign-in: finding out whether the address is a DaMail
 * server and whether an access gate stands in front of it (docs/adr: access gate), and getting past that gate.
 */
class SessionRepository(
    private val store: SessionStore,
    private val network: () -> DamailNetwork,
    private val cache: () -> JsonCache,
    private val scope: CoroutineScope,
) : ServerUrlSource,
    SetupFlow {
    /** What requests go to: the signed-in session's server, or the one the setup wizard is working on ([pending]). */
    @Volatile private var serverUrl: HttpUrl? = null

    /** Server of an unfinished setup. Survives store updates (cookies are written while the wizard runs). */
    @Volatile private var pending: HttpUrl? = null

    @Volatile private var loaded = false

    val state: StateFlow<SessionState> =
        store.session
            .onEach {
                if (it != null) {
                    serverUrl = it.serverUrl.toHttpUrlOrNull()
                } else if (pending == null) {
                    serverUrl = null
                }
                loaded = true
            }.map { if (it == null) SessionState.SignedOut else SessionState.SignedIn(it) }
            .stateIn(scope, SharingStarted.Eagerly, SessionState.Loading)

    override val lastSignIn = store.lastSignIn

    override val lastGateClientId = store.lastGateClientId

    init {
        scope.launch {
            network().sessionEvents.sessionExpired.collect {
                // The server ended our session; the gate in front of it may well still let us through.
                if (state.value is SessionState.SignedIn) signOut(keepGate = true)
            }
        }
    }

    override fun current(): HttpUrl? {
        if (!loaded && serverUrl == null) {
            serverUrl = runBlocking { store.current()?.serverUrl?.toHttpUrlOrNull() }
        }
        return serverUrl
    }

    /** The server whose gate is being passed: the wizard's, or the signed-in one (re-verify). */
    override fun gateTarget(): HttpUrl? = current()

    // ---- setup: server and gate -------------------------------------------------------------

    /** Wizard step "server": normalizes [server], asks it who it is and whether a gate stands in front of it. */
    override suspend fun probe(server: String): ServerProbe {
        val url = ServerUrls.normalize(server) ?: return ServerProbe.Failed(SignInError.InvalidUrl)
        val known = pending ?: serverUrl ?: store.lastSignIn.first().first.toHttpUrlOrNull()
        // Gate cookies and token belong to one server; another address starts from scratch.
        if (known != null && known.originKey() != url.originKey()) forgetGate()
        pending = url
        serverUrl = url
        return runProbe(url)
    }

    /**
     * Wizard step "gate" / re-verify prompt, service token: tries [clientId] and [clientSecret] against the server.
     * Kept only when the gate lets us through; otherwise the previous token (if any) stays.
     */
    override suspend fun verifyWithServiceToken(clientId: String, clientSecret: String): ServerProbe {
        val url = current() ?: return ServerProbe.Failed(SignInError.InvalidUrl)
        val gate = network().accessGate
        val previous = gate.serviceToken()
        gate.setServiceToken(ServiceToken(url.originKey(), clientId.trim(), clientSecret.trim()))
        val result = runProbe(url)
        if (result is ServerProbe.Ready) {
            store.saveLastGateClientId(clientId.trim())
            gate.restored()
        } else {
            gate.setServiceToken(previous)
        }
        return result
    }

    /**
     * Wizard step "gate" / re-verify prompt, browser sign-in: [cookieHeader] is what the system cookie store holds
     * for the server origin after the user finished the gate's sign-in. Kept only when the gate lets us through.
     */
    override suspend fun verifyWithGateCookies(cookieHeader: String?): ServerProbe {
        val url = current() ?: return ServerProbe.Failed(SignInError.InvalidUrl)
        val jar = network().cookieJar
        jar.importGateCookies(GateCookies.fromCookieHeader(cookieHeader, url))
        val result = runProbe(url)
        if (result is ServerProbe.Ready) network().accessGate.restored() else jar.clearGate()
        return result
    }

    /** Forget the gate's cookies and the service token (another server, or an explicit sign-out). */
    fun forgetGate() {
        network().cookieJar.clearGate()
        network().accessGate.setServiceToken(null)
    }

    private suspend fun runProbe(url: HttpUrl): ServerProbe = try {
        val status = apiCall { network().service<AuthApi>().status() }
        if (status.needsSetup) ServerProbe.Failed(SignInError.NeedsSetup) else ServerProbe.Ready(url)
    } catch (e: DamailException.Gated) {
        ServerProbe.Gated(url, e.info)
    } catch (e: DamailException) {
        ServerProbe.Failed(e.asSignInError())
    }

    private fun DamailException.asSignInError(): SignInError = when (this) {
        is DamailException.Gated -> SignInError.Gated(info)
        is DamailException.Http -> if (status == 404) SignInError.NotDamail else SignInError.Rejected(message)
        is DamailException.Unauthorized -> SignInError.Rejected(message)
        is DamailException.Protocol -> SignInError.NotDamail
        is DamailException.Network -> SignInError.Network(cause ?: this)
    }

    // ---- sign-in / sign-out -------------------------------------------------------------------

    override suspend fun signIn(server: String, username: String, password: String): SignInError? {
        val url = ServerUrls.normalize(server) ?: return SignInError.InvalidUrl
        // Pending, so the session store's updates (cookies are written meanwhile) do not reset the server under us.
        pending = url
        serverUrl = url
        val api = network().service<AuthApi>()
        val error =
            try {
                val status = apiCall { api.status() }
                if (status.needsSetup) {
                    SignInError.NeedsSetup
                } else {
                    // A leftover session of an earlier sign-in goes; the gate's cookies stay, we may need them.
                    network().cookieJar.clearSession()
                    val user = apiCall { api.login(LoginRequest(username.trim(), password)) }
                    cache().clear()
                    store.save(Session(url.toString(), user.id, user.username))
                    pending = null
                    network().accessGate.reset()
                    null
                }
            } catch (e: DamailException) {
                e.asSignInError()
            }
        return error
    }

    /**
     * Local sign-out: forget the cookie, the session and all cached mail. Unless [keepGate], the access gate's
     * cookies and service token go too (they are credentials for this server); the last server and user name
     * stay to prefill the setup wizard.
     */
    suspend fun signOut(keepGate: Boolean = false) {
        pending = null
        if (keepGate) {
            network().cookieJar.clearSession()
        } else {
            network().cookieJar.clear()
            network().accessGate.setServiceToken(null)
        }
        network().accessGate.reset()
        store.clearSession(keepGate)
        cache().clear()
    }
}

package app.damail.android.core.data.session

import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.LoginRequest
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailNetwork
import app.damail.android.core.network.ServerUrlSource
import app.damail.android.core.network.ServerUrls
import app.damail.android.core.network.api.AuthApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
}

/**
 * Sign-in state. Signing out is local only (ADR 0005): it forgets this device's cookie and cache
 * but does not call the server's logout, which would sign out every device including the web.
 */
class SessionRepository(
    private val store: SessionStore,
    private val network: () -> DamailNetwork,
    private val cache: () -> JsonCache,
    private val scope: CoroutineScope,
) : ServerUrlSource {
    @Volatile private var serverUrl: HttpUrl? = null

    @Volatile private var loaded = false

    val state: StateFlow<SessionState> =
        store.session
            .onEach {
                serverUrl = it?.serverUrl?.toHttpUrlOrNull()
                loaded = true
            }.map { if (it == null) SessionState.SignedOut else SessionState.SignedIn(it) }
            .stateIn(scope, SharingStarted.Eagerly, SessionState.Loading)

    val lastSignIn = store.lastSignIn

    init {
        scope.launch {
            network().sessionEvents.sessionExpired.collect {
                if (state.value is SessionState.SignedIn) signOut()
            }
        }
    }

    override fun current(): HttpUrl? {
        if (!loaded && serverUrl == null) {
            serverUrl = runBlocking { store.current()?.serverUrl?.toHttpUrlOrNull() }
        }
        return serverUrl
    }

    suspend fun signIn(server: String, username: String, password: String): SignInError? {
        val url = ServerUrls.normalize(server) ?: return SignInError.InvalidUrl
        val previous = serverUrl
        serverUrl = url
        val api = network().service<AuthApi>()
        val error =
            try {
                val status = apiCall { api.status() }
                if (status.needsSetup) {
                    SignInError.NeedsSetup
                } else {
                    network().cookieJar.clear()
                    val user = apiCall { api.login(LoginRequest(username.trim(), password)) }
                    cache().clear()
                    store.save(Session(url.toString(), user.id, user.username))
                    null
                }
            } catch (e: DamailException.Http) {
                if (e.status == 404) SignInError.NotDamail else SignInError.Rejected(e.message)
            } catch (e: DamailException.Unauthorized) {
                SignInError.Rejected(e.message)
            } catch (e: DamailException.Protocol) {
                SignInError.NotDamail
            } catch (e: DamailException.Network) {
                SignInError.Network(e.cause ?: e)
            }
        if (error != null) serverUrl = previous
        return error
    }

    /** Local sign-out: forget the cookie, the session and all cached mail. */
    suspend fun signOut() {
        network().cookieJar.clear()
        store.clearSession()
        cache().clear()
    }
}

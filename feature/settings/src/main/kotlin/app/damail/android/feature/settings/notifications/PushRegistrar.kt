package app.damail.android.feature.settings.notifications

import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.model.WebPushConfig
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** `<server>#<userId>`: the identity a baseline and a push registration belong to. */
fun Session.userKey(): String = "$serverUrl#$userId"

/** What the settings screen shows about push (ADR 0026). */
data class PushUiState(
    /** The server can do Web Push and the user switched notifications on: the row is shown. */
    val supported: Boolean = false,
    /** Package of the distributor we are registered with; null while not registered. */
    val distributor: String? = null,
)

/** What the screens and the sign-out flow need from the push registration. */
interface PushControl {
    val state: StateFlow<PushUiState>

    /** Looks at everything again, e.g. after the user installed a distributor. */
    fun refresh()

    /** The user chose [distributor]: registers with it, the server's channel moves over. */
    fun use(distributor: String)

    /**
     * Sign-out step one: deletes the server channel while the session cookie still exists. Gives up after a few
     * seconds and never throws, so signing out cannot hang on a slow server. Local cleanup follows from the
     * session turning signed-out.
     */
    suspend fun beforeSignOut()
}

/** Used until the app wires the real registration (and in tests of screens that do not care about push). */
object NoPushControl : PushControl {
    override val state: StateFlow<PushUiState> = MutableStateFlow(PushUiState())

    override fun refresh() = Unit

    override fun use(distributor: String) = Unit

    override suspend fun beforeSignOut() = Unit
}

/** Runs [signOut] after the push channel was removed from the server (the cookie is still valid at that point). */
suspend fun PushControl.signOutAfterCleanup(signOut: suspend () -> Unit) {
    beforeSignOut()
    signOut()
}

/** The UnifiedPush connector, as far as the registration logic needs it. The Android side is [AndroidPushConnector]. */
interface PushConnector {
    /**
     * The distributor to use: the saved one, or the user's default (which is saved now). Null when none is installed
     * or the user still has to choose between several.
     */
    fun distributor(): String?

    /** The saved distributor's package without changing anything. */
    fun saved(): String?

    /** Makes [distributor] the one to use (what the user picked before an unregister dropped it). */
    fun use(distributor: String)

    /** Whether the distributor app [distributor] is still installed. */
    fun isInstalled(distributor: String): Boolean

    /**
     * Whether [distributor] is in Android's stopped state (installed and never opened, or force-stopped): it drops every
     * broadcast, so a registration sent to it is lost. Opening its activity (the link flow) ends the state.
     */
    fun isStopped(distributor: String): Boolean

    /** Asks the distributor for an endpoint (it answers with [PushRegistrar.onNewEndpoint]). False when [vapidKey] is invalid. */
    fun register(vapidKey: String, description: String): Boolean

    /** Forgets the registration and its keys and tells the distributor. */
    fun unregister()

    /** Whether the connector holds any registration or distributor for us. */
    fun isRegistered(): Boolean
}

sealed interface ServerSupport {
    /** The server speaks Web Push and signs with [vapidKey]. */
    data class Supported(val vapidKey: String) : ServerSupport

    /** A server without the feature (404 on the VAPID route). */
    data object Unsupported : ServerSupport

    /** Could not find out (no network, gate, server trouble): keep things as they are. */
    data object Unknown : ServerSupport
}

/** What one look at the server found out. */
data class ServerChannels(
    val support: ServerSupport,
    /** The ids of the channels the server lists; null when the list could not be read. */
    val channelIds: Set<Long>?,
)

/** The `webpush` channel on the DaMail server. Failures are [app.damail.android.core.network.DamailException]. */
interface ChannelGateway {
    /**
     * Asks the server what it can do and which channels it has: one list request, plus the VAPID key request only when the
     * list says the server has Web Push. The list is the one route every version has; a route an older server lacks
     * is answered with its web page, so it is never requested to find out.
     */
    suspend fun probe(): ServerChannels

    /** Creates the channel and returns its id. */
    suspend fun create(name: String, config: WebPushConfig): Long

    /** False when the channel does not exist any more (the server deletes one itself when its endpoint is gone). */
    suspend fun update(id: Long, config: WebPushConfig): Boolean

    suspend fun delete(id: Long)
}

/**
 * The channel this install created: whose it is, which one, and a digest of the endpoint and keys it holds so a
 * repeated endpoint announcement changes nothing. The endpoint itself is not kept (it is a capability URL).
 * [distributor]: the package that gave the endpoint, to notice that it was uninstalled; null when that is not known.
 */
data class PushRegistration(val userKey: String, val channelId: Long, val digest: String, val distributor: String? = null)

interface PushRegistrations {
    suspend fun load(): PushRegistration?

    suspend fun save(registration: PushRegistration)

    suspend fun clear()
}

private sealed interface Wish {
    /** The signed-in user's [userKey], or null. */
    val user: String?
        get() = null

    /** The session is not known yet. */
    data object Unknown : Wish

    data object SignedOut : Wish

    /** Signed in with notifications switched off. */
    data class Off(override val user: String) : Wish

    /** Signed in with notifications on: push should be registered if the server and a distributor allow it. */
    data class On(override val user: String) : Wish
}

private class PendingEndpoint(val config: WebPushConfig, val digest: String)

/** A registration sent to [distributor] that it has not answered yet. */
private class AskedDistributor(val distributor: String, val vapidKey: String, val since: TimeMark)

/**
 * Keeps the UnifiedPush registration, the connector's endpoint and the server's `webpush` channel in step (ADR 0026).
 * The whole decision logic lives here, away from Android, so it is tested with fakes.
 *
 * Wanted: signed in, notifications on, the server supports Web Push (VAPID route answers) and a distributor is there.
 * Then [reconcile] registers with the distributor; the distributor answers with an endpoint ([onNewEndpoint]) and we
 * create the channel (POST), or change the one we have (PATCH, and POST again when it is gone). Not wanted: the
 * registration is dropped locally, and the channel deleted when the session is still valid.
 *
 * A channel the server deleted behind our back (it does that when the endpoint answers 404 or 410) is noticed on the
 * next [reconcile]: the stored id is no longer listed. The distributor would keep announcing the same endpoint, so the
 * registration is dropped and made again to get a fresh endpoint, and the channel is created anew.
 *
 * One registration at a time: several things call for a [reconcile] at the same moment (the session, the resumed screen,
 * the picker), and the built-in distributor asks Play services for an address on every registration it gets. First registrations that
 * overlap are given different addresses and only one of them stays valid, not always the one that arrives last. So
 * nothing is sent while an answer is due.
 *
 * Everything that changes state runs under one lock, so events from the distributor and the session cannot interleave.
 * The server request that finds out about support runs outside it, so a slow network never holds the events back.
 */
class PushRegistrar(
    private val session: StateFlow<SessionState>,
    private val enabled: Flow<Boolean>,
    private val connector: PushConnector,
    private val channels: ChannelGateway,
    private val registrations: PushRegistrations,
    private val deviceName: String,
    private val scope: CoroutineScope,
    private val remoteTimeoutMillis: Long = REMOTE_TIMEOUT_MILLIS,
    private val retryDelaysMillis: List<Long> = RETRY_DELAYS_MILLIS,
    private val clock: TimeSource = TimeSource.Monotonic,
    /** Called with anything unexpected; the registration carries on (a push problem must never crash the app). */
    private val onError: (Throwable) -> Unit = {},
) : PushControl,
    PushEndpoints {
    private val lock = Mutex()
    private val ui = MutableStateFlow(PushUiState())
    override val state: StateFlow<PushUiState> = ui.asStateFlow()

    // Guarded by [lock].
    private var asked: AskedDistributor? = null
    private var pending: PendingEndpoint? = null
    private var retries = 0
    private var retryJob: Job? = null

    /** Follows the session and the switch for as long as it is collected. */
    suspend fun run() {
        combine(session, enabled) { s, e -> wish(s, e) }.distinctUntilChanged().collect { reconcile() }
    }

    override fun refresh() {
        scope.launch { reconcile() }
    }

    override fun use(distributor: String) {
        scope.launch {
            guarded { lock.withLock { connector.use(distributor) } }
            reconcile()
        }
    }

    private suspend fun currentWish(): Wish = wish(session.value, enabled.first())

    private fun wish(session: SessionState, enabled: Boolean): Wish = when (session) {
        SessionState.Loading -> Wish.Unknown
        SessionState.SignedOut -> Wish.SignedOut
        is SessionState.SignedIn -> session.session.userKey().let { if (enabled) Wish.On(it) else Wish.Off(it) }
    }

    /** Brings the registration in line with what is wanted now. */
    suspend fun reconcile() = guarded {
        // Finding out about support and about our channel are network calls: not under the lock.
        val first = currentWish()
        var support: ServerSupport? = null
        var gone: PushRegistration? = null
        if (first is Wish.On) {
            // Read before asking: a channel created while the list is on its way is not in it, and not gone either.
            val saved = registrations.load()?.takeIf { it.userKey == first.user }
            val probe = channels.probe()
            support = probe.support
            if (support is ServerSupport.Supported) {
                // Only a clear "not listed" counts; an error or an unknown answer changes nothing.
                if (saved != null && probe.channelIds?.contains(saved.channelId) == false) gone = saved
            }
        }
        lock.withLock {
            when (val wish = currentWish()) {
                Wish.Unknown -> Unit
                Wish.SignedOut -> teardown(registrations.load(), remote = false)
                is Wish.Off -> registrations.load().let { teardown(it, remote = it?.userKey == wish.user) }
                is Wish.On -> if (support != null) activate(wish.user, support, gone)
            }
        }
    }

    private suspend fun activate(user: String, support: ServerSupport, gone: PushRegistration?) {
        var registration = registrations.load()
        if (registration != null && registration.userKey != user) {
            // Another account or server: the old channel is out of reach (its session is gone).
            teardown(registration, remote = false)
            registration = null
        }
        val uninstalled = registration?.distributor?.let { !connector.isInstalled(it) } == true
        if (registration != null && uninstalled) {
            // Ahead of anything else that asks the library for the distributor: when it finds that one missing, it sends
            // itself an "unregistered" broadcast, which arrives while the next distributor is being set up and takes that
            // one with it. The channel stays: the endpoint of the next distributor changes it.
            cancelPending()
            connector.unregister()
            registration = registration.copy(distributor = null).also { registrations.save(it) }
        }
        if (registration != null && gone != null && registration.channelId == gone.channelId) {
            // The server dropped our channel. Once per reconcile: forget the registration (keeping the chosen
            // distributor), so the registration below gets a new token, new keys and a fresh endpoint.
            cancelPending()
            unregisterKeepingDistributor()
            registrations.clear()
            registration = null
        }
        when (support) {
            ServerSupport.Unknown -> return

            ServerSupport.Unsupported -> teardown(registration, remote = false)

            is ServerSupport.Supported -> {
                val distributor = connector.distributor()
                // Nothing to register with, or it would not hear us: the row stays "Off" until the user taps it, which
                // starts the distributor and ends its stopped state.
                if (distributor == null || connector.isStopped(distributor)) {
                    if (registration != null && uninstalled) {
                        // No other one to take over: the channel leads nowhere now.
                        deleteRemote(registration)
                        registrations.clear()
                    }
                    ui.value = PushUiState(supported = true)
                    return
                }
                if (!isAnswerDue(distributor, support.vapidKey)) {
                    if (!connector.register(support.vapidKey, deviceName)) {
                        teardown(registration, remote = false)
                        return
                    }
                    asked = AskedDistributor(distributor, support.vapidKey, clock.markNow())
                }
                ui.value = PushUiState(supported = true, distributor = if (registration != null) connector.saved() else null)
            }
        }
    }

    /** Whether [distributor] still owes us the answer to the same registration. A lost one is given up after a while. */
    private fun isAnswerDue(distributor: String, vapidKey: String): Boolean = asked?.let {
        it.distributor == distributor && it.vapidKey == vapidKey && it.since.elapsedNow() < ANSWER_TIMEOUT
    } ?: false

    /** The distributor announced an endpoint (the first time, again after every start, or a changed one). */
    override suspend fun onNewEndpoint(endpoint: String, p256dh: String?, auth: String?) = guarded {
        lock.withLock {
            asked = null
            // The server cannot encrypt without the keys.
            if (p256dh.isNullOrEmpty() || auth.isNullOrEmpty()) return@withLock
            // A late event after switch-off or sign-out is dropped; the teardown already ran or is about to.
            val user = (currentWish() as? Wish.On)?.user ?: return@withLock
            val config = WebPushConfig(endpoint, p256dh, auth)
            val digest = digestOf(config)
            val registration = registrations.load()?.takeIf { it.userKey == user }
            if (registration?.digest == digest) {
                val distributor = connector.saved()
                if (distributor != registration.distributor) registrations.save(registration.copy(distributor = distributor))
                ui.update { it.copy(supported = true, distributor = connector.saved()) }
                return@withLock
            }
            pending = PendingEndpoint(config, digest)
            retries = 0
            publish(user, registration)
        }
    }

    /** Creates or updates the channel for [pending]. Retries later when the server cannot be reached. */
    private suspend fun publish(user: String, registration: PushRegistration?) {
        val endpoint = pending ?: return
        try {
            val id =
                if (registration != null && channels.update(registration.channelId, endpoint.config)) {
                    registration.channelId
                } else {
                    channels.create(deviceName, endpoint.config)
                }
            registrations.save(PushRegistration(user, id, endpoint.digest, connector.saved()))
            pending = null
            retryJob?.cancel()
            ui.value = PushUiState(supported = true, distributor = connector.saved())
        } catch (e: DamailException) {
            if (isTransient(e)) scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        val wait = retryDelaysMillis.getOrNull(retries++) ?: return
        retryJob?.cancel()
        retryJob =
            scope.launch {
                delay(wait)
                guarded {
                    lock.withLock {
                        val user = (currentWish() as? Wish.On)?.user ?: return@withLock
                        publish(user, registrations.load()?.takeIf { it.userKey == user })
                    }
                }
            }
    }

    /** The distributor could not register us. The next [reconcile] asks again. */
    override suspend fun onRegistrationFailed() {
        lock.withLock { asked = null }
    }

    /** The distributor dropped our registration (user removed it, logged out, or 30 days without contact). */
    override suspend fun onUnregistered() = guarded {
        lock.withLock {
            val registration = registrations.load()
            cancelPending()
            if (registration != null) {
                if ((currentWish() as? Wish.On)?.user == registration.userKey) deleteRemote(registration)
                registrations.clear()
            }
            ui.update { it.copy(distributor = null) }
        }
    }

    override suspend fun beforeSignOut() {
        try {
            withTimeoutOrNull(remoteTimeoutMillis) {
                lock.withLock {
                    val registration = registrations.load() ?: return@withLock
                    if (currentWish().user == registration.userKey) attempt { channels.delete(registration.channelId) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Signing out must go on whatever happens here.
        }
    }

    private suspend fun teardown(registration: PushRegistration?, remote: Boolean) {
        cancelPending()
        if (registration != null && remote) deleteRemote(registration)
        if (registration != null || connector.isRegistered()) unregisterKeepingDistributor()
        if (registration != null) registrations.clear()
        ui.value = PushUiState()
    }

    /**
     * Drops the registration and its keys. The library forgets the saved distributor together with its last
     * registration, but the choice of distributor belongs to the device, not to a registration: with two installed and
     * no default the user would have to pick again after every switch-off or sign-out. So it is put back, unless that
     * app is gone by now. (A distributor that went away on its own is not restored: [onUnregistered] does not come here.)
     */
    private fun unregisterKeepingDistributor() {
        val distributor = connector.saved()
        connector.unregister()
        if (distributor != null && connector.isInstalled(distributor)) connector.use(distributor)
    }

    private suspend fun deleteRemote(registration: PushRegistration) {
        withTimeoutOrNull(remoteTimeoutMillis) { attempt { channels.delete(registration.channelId) } }
    }

    private fun cancelPending() {
        asked = null
        pending = null
        retries = 0
        retryJob?.cancel()
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun isTransient(e: DamailException): Boolean = when (e) {
        is DamailException.Network -> true
        is DamailException.Http -> e.status >= 500 || e.status == 408 || e.status == 429
        else -> false
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
        }
    }

    companion object {
        /** Sign-out and switch-off wait this long for the server before moving on. */
        const val REMOTE_TIMEOUT_MILLIS = 3_000L

        /** How long a registration may stay unanswered (the built-in distributor gives Play services 10 seconds). */
        val ANSWER_TIMEOUT = 30.seconds

        /** After a failed channel request: try again after these waits, then leave it to the next start. */
        val RETRY_DELAYS_MILLIS = listOf(30_000L, 120_000L, 600_000L)

        fun digestOf(config: WebPushConfig): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest("${config.endpoint}\n${config.p256dh}\n${config.auth}".toByteArray())
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}

package app.damail.android.core.data.live

import app.damail.android.core.data.session.SessionState
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.AccessGate
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps one SSE connection open while the app is in the foreground and signed in (ADR 0007).
 * Reconnects with exponential backoff (1 s → 30 s). Background delivery is WorkManager's job.
 * The server does not repeat what happened while nobody listened, so every connection but a user's first one
 * is followed by a [catchUp].
 */
class LiveEvents internal constructor(
    /** Opens the event stream for a user id. */
    private val connect: (Long) -> Flow<LiveEvent>,
    private val gate: AccessGate,
    session: StateFlow<SessionState>,
    scope: CoroutineScope,
) {
    constructor(network: DamailNetwork, session: StateFlow<SessionState>, scope: CoroutineScope) :
        this({ network.events.connect(it) }, network.accessGate, session, scope)

    private val foreground = MutableStateFlow(false)
    private val _events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 64)
    private val _connected = MutableStateFlow(false)

    /** All server events. Screens refresh their data on the ones they care about. */
    val events: SharedFlow<LiveEvent> = _events.asSharedFlow()
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    init {
        scope.launch {
            // The screens load by themselves when the app starts; only a user's later connections can have missed something.
            var lastUser: Long? = null
            combine(session, foreground) { s, fg -> (s as? SessionState.SignedIn)?.session?.userId?.takeIf { fg } }
                .distinctUntilChanged()
                .collectLatest { userId ->
                    if (userId == null) {
                        _connected.value = false
                    } else {
                        val again = lastUser == userId
                        lastUser = userId
                        runConnection(userId, again)
                    }
                }
        }
    }

    /** Screens only reload on events they know; this is the "something may have changed" burst after a gap in the stream. */
    private suspend fun catchUp() {
        _events.emit(LiveEvent.MessagesUpdated(accountId = LiveEvent.ANY_ACCOUNT, folderId = 0))
        _events.emit(LiveEvent.DraftsUpdated(accountId = LiveEvent.ANY_ACCOUNT, draftId = 0, status = ""))
        _events.emit(LiveEvent.FollowUpsUpdated(accountId = LiveEvent.ANY_ACCOUNT))
    }

    fun setForeground(value: Boolean) {
        foreground.value = value
    }

    /** @param again this user had a connection before: something may have happened since then */
    private suspend fun runConnection(userId: Long, again: Boolean) {
        var attempt = 0
        var gap = again
        while (true) {
            val epoch = gate.epoch.value
            try {
                connect(userId).collect { event ->
                    if (event is LiveEvent.Ready) {
                        attempt = 0
                        _connected.value = true
                    }
                    _events.emit(event)
                    if (event is LiveEvent.Ready && gap) catchUp()
                }
            } catch (e: CancellationException) {
                _connected.value = false
                throw e
            } catch (e: DamailException.Gated) {
                // An access gate (Cloudflare Access …) stopped us, the DaMail session is fine: wait until the user
                // verified again, reconnect, and nudge the screens to reload what failed in the meantime.
                _connected.value = false
                gate.epoch.first { it != epoch }
                attempt = 0
                catchUp()
                continue
            } catch (e: DamailException.Unauthorized) {
                _connected.value = false
                return
            } catch (_: Exception) {
                // fall through to backoff
            }
            _connected.value = false
            gap = true
            delay(minOf(30_000L, 1_000L shl minOf(attempt++, 5)))
        }
    }
}

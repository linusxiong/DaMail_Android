package app.damail.android.core.data.live

import app.damail.android.core.data.session.SessionState
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.DamailNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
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
 */
class LiveEvents(private val network: DamailNetwork, session: StateFlow<SessionState>, scope: CoroutineScope) {
    private val foreground = MutableStateFlow(false)
    private val _events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 64)
    private val _connected = MutableStateFlow(false)

    /** All server events. Screens refresh their data on the ones they care about. */
    val events: SharedFlow<LiveEvent> = _events.asSharedFlow()
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    init {
        scope.launch {
            combine(session, foreground) { s, fg -> (s as? SessionState.SignedIn)?.session?.userId?.takeIf { fg } }
                .distinctUntilChanged()
                .collectLatest { userId -> if (userId != null) runConnection(userId) else _connected.value = false }
        }
    }

    /** Screens only reload on events they know; this is the "something may have changed" burst after an outage. */
    private suspend fun catchUp() {
        _events.emit(LiveEvent.MessagesUpdated(accountId = 0, folderId = 0))
        _events.emit(LiveEvent.DraftsUpdated(accountId = 0, draftId = 0, status = ""))
        _events.emit(LiveEvent.FollowUpsUpdated(accountId = 0))
    }

    fun setForeground(value: Boolean) {
        foreground.value = value
    }

    private suspend fun runConnection(userId: Long) {
        var attempt = 0
        while (true) {
            val epoch = network.accessGate.epoch.value
            try {
                network.events.connect(userId).collect { event ->
                    if (event is LiveEvent.Ready) {
                        attempt = 0
                        _connected.value = true
                    }
                    _events.emit(event)
                }
            } catch (e: CancellationException) {
                _connected.value = false
                throw e
            } catch (e: DamailException.Gated) {
                // An access gate (Cloudflare Access …) stopped us, the DaMail session is fine: wait until the user
                // verified again, reconnect, and nudge the screens to reload what failed in the meantime.
                _connected.value = false
                network.accessGate.epoch.first { it != epoch }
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
            delay(minOf(30_000L, 1_000L shl minOf(attempt++, 5)))
        }
    }
}

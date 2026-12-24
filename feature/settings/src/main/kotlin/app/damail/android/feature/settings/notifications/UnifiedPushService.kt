package app.damail.android.feature.settings.notifications

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/** Asks WorkManager to run the new-mail check right away. */
fun interface MailCheckTrigger {
    fun checkNow()
}

/** What the distributor tells us, in terms the app logic understands (no connector types). */
interface PushEvents {
    fun onNewEndpoint(endpoint: String, p256dh: String?, auth: String?)

    fun onMessage(content: ByteArray, decrypted: Boolean)

    fun onRegistrationFailed()

    fun onUnregistered()
}

/** What the distributor's events change in the registration; implemented by [PushRegistrar]. */
interface PushEndpoints {
    suspend fun onNewEndpoint(endpoint: String, p256dh: String?, auth: String?)

    suspend fun onRegistrationFailed()

    suspend fun onUnregistered()
}

/**
 * Connects the distributor's events to the registration and to message handling.
 *
 * - New mail: the existing check runs at once, expedited, so its notification content, dedup and "not while the app
 *   is in front" rules stay exactly the same as for the 15-minute check.
 * - Other server events: shown as they are, but only while signed in and with notifications switched on.
 * - Anything else is ignored.
 */
class PushEventHandler(
    /** Looked up per event: the real one is built on first use. */
    private val endpoints: () -> PushEndpoints,
    private val trigger: MailCheckTrigger,
    private val notifier: ServerEventNotifier,
    /** Signed in with the notification switch on. */
    private val active: suspend () -> Boolean,
    private val scope: CoroutineScope,
) : PushEvents {
    override fun onNewEndpoint(endpoint: String, p256dh: String?, auth: String?) {
        scope.launch { endpoints().onNewEndpoint(endpoint, p256dh, auth) }
    }

    override fun onMessage(content: ByteArray, decrypted: Boolean) {
        when (val action = PushMessages.route(content, decrypted)) {
            // Straight away: the distributor keeps the app awake for only a few seconds.
            PushAction.CheckMail -> trigger.checkNow()

            is PushAction.ShowEvent -> scope.launch { if (active()) notifier.show(action.title, action.body, action.id) }

            PushAction.Ignore -> Unit
        }
    }

    override fun onRegistrationFailed() {
        scope.launch { endpoints().onRegistrationFailed() }
    }

    override fun onUnregistered() {
        scope.launch { endpoints().onUnregistered() }
    }
}

/** Where the service finds the running app's handler; set once by [NewMailBackground.start] in `Application.onCreate`. */
internal object PushRuntime {
    @Volatile var events: PushEvents? = null

    @Volatile var control: PushControl? = null
}

/**
 * Receives the distributor's events (UnifiedPush connector 3.x). Not exported: the connector's own receiver gets the
 * broadcasts (it only accepts the secret per-registration token) and binds to this service inside the app.
 */
class UnifiedPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        PushRuntime.events?.onNewEndpoint(endpoint.url, endpoint.pubKeySet?.pubKey, endpoint.pubKeySet?.auth)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        PushRuntime.events?.onMessage(message.content, message.decrypted)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        // The next start, or the settings screen, registers again. Nothing to undo: no endpoint was announced.
        Log.w(TAG, "registration failed: $reason")
        PushRuntime.events?.onRegistrationFailed()
    }

    override fun onUnregistered(instance: String) {
        PushRuntime.events?.onUnregistered()
    }

    // onTempUnavailable keeps its default: the 15-minute check covers the gap until the distributor is back.

    private companion object {
        const val TAG = "DamailPush"
    }
}

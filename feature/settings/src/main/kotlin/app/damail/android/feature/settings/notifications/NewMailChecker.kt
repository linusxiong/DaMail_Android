package app.damail.android.feature.settings.notifications

import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.network.DamailException
import java.time.Instant

/** Shows and removes the system notifications. The Android implementation is [AndroidNewMailNotifier]. */
interface NewMailNotifier {
    /** False when the user (or the system) blocks our notifications; nothing is fetched then. */
    fun canPost(): Boolean

    fun show(mail: List<NewMail>)

    fun clearAll()
}

enum class CheckOutcome {
    /** Checked (possibly with nothing new). */
    Done,

    /** Not applicable: signed out, switched off, notifications blocked, or the session expired. */
    Skipped,

    /** Network or server trouble; let WorkManager retry with backoff. */
    Retry,
}

/**
 * One background check (ADR 0007): fetch the inbox, diff it against the stored baseline, notify.
 * Everything Android-specific is injected so the decision logic is unit tested with fakes.
 *
 * The baseline is saved before notifying: a crash in between loses a notification rather than
 * repeating one. While the app is visible the baseline still advances (live events cover it) but
 * nothing is posted.
 */
class NewMailChecker(
    private val inbox: suspend () -> List<ThreadSummary>,
    private val states: NewMailStates,
    private val notifier: NewMailNotifier,
    /** `<server>#<userId>` of the signed-in user, or null when signed out. */
    private val user: suspend () -> String?,
    private val enabled: suspend () -> Boolean,
    private val isForeground: () -> Boolean,
    private val now: () -> Instant = Instant::now,
) {
    /**
     * Notifications can be posted but no check has recorded what is in the inbox yet: the next mail would only become the
     * baseline and be missed. That is so right after the user allowed them, as the check at the sign-in came too early.
     */
    suspend fun needsBaseline(): Boolean {
        val user = user() ?: return false
        return enabled() && notifier.canPost() && states.load(user) == null
    }

    suspend fun run(): CheckOutcome {
        val user = user() ?: return CheckOutcome.Skipped
        if (!enabled()) return CheckOutcome.Skipped
        if (!notifier.canPost()) {
            // A fresh baseline when the user allows notifications again, instead of a burst of old mail.
            states.clear()
            return CheckOutcome.Skipped
        }
        val threads =
            try {
                inbox()
            } catch (_: DamailException.Unauthorized) {
                return CheckOutcome.Skipped
            } catch (_: DamailException) {
                return CheckOutcome.Retry
            }
        val checkedAt = now()
        val detection = NewMailDetector.detect(states.load(user), threads, checkedAt)
        states.save(user, detection.state, checkedAt.toEpochMilli())
        if (detection.fresh.isNotEmpty() && !isForeground()) notifier.show(detection.fresh)
        return CheckOutcome.Done
    }
}

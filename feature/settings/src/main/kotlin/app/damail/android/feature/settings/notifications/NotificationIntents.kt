package app.damail.android.feature.settings.notifications

import android.content.ComponentName
import android.content.Intent

/**
 * The one intent shape a notification tap produces. `MainActivity` is exported, so anything that
 * arrives there is untrusted (docs/spec/security.md): it is accepted only through [threadIdOf].
 */
object NotificationIntents {
    const val ACTION_OPEN_THREAD = "app.damail.android.action.OPEN_THREAD"
    const val EXTRA_THREAD_ID = "app.damail.android.extra.THREAD_ID"
    const val MAX_THREAD_ID_LENGTH = 200

    /** Explicit intent for the notification's immutable PendingIntent. */
    fun openThread(activity: ComponentName, threadId: String): Intent = Intent(ACTION_OPEN_THREAD)
        .setComponent(activity)
        .putExtra(EXTRA_THREAD_ID, threadId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The thread to open, or null when [intent] is not a well-formed open-thread request. */
    fun threadIdOf(intent: Intent?): String? {
        if (intent?.action != ACTION_OPEN_THREAD) return null
        val id = runCatching { intent.getStringExtra(EXTRA_THREAD_ID) }.getOrNull() ?: return null
        return id.takeIf(::isValidThreadId)
    }

    /** Server thread ids are short opaque tokens: printable ASCII, no whitespace. */
    fun isValidThreadId(id: String): Boolean = id.length in 1..MAX_THREAD_ID_LENGTH && id.all { it.code in 0x21..0x7E }
}

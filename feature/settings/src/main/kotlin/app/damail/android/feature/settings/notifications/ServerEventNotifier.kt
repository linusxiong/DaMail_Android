package app.damail.android.feature.settings.notifications

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.damail.android.feature.settings.R
import app.damail.android.core.ui.R as CoreR

/** Shows a server event (`test`, `message.verification`, `rule.matched`, …) that arrived by push. */
fun interface ServerEventNotifier {
    fun show(title: String, body: String)
}

/**
 * System notification for a pushed server event, in its own channel so the user can silence it apart from new mail.
 * Tapping opens the app through an explicit, immutable PendingIntent (docs/spec/security.md).
 */
class AndroidServerEventNotifier(context: Context, private val activity: ComponentName) : ServerEventNotifier {
    private val context: Context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)

    fun ensureChannel() {
        manager.createNotificationChannel(
            NotificationChannelCompat
                .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.settings_channel_server_events))
                .build(),
        )
    }

    private fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannelCompat(CHANNEL_ID)
        return channel == null || channel.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    @SuppressLint("MissingPermission") // canPost() covers POST_NOTIFICATIONS through areNotificationsEnabled()
    override fun show(title: String, body: String) {
        if (!canPost()) return
        ensureChannel()
        val openApp =
            PendingIntent.getActivity(
                context,
                0,
                Intent(
                    Intent.ACTION_MAIN,
                ).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_mail)
                .setContentTitle(title.ifEmpty { context.applicationInfo.loadLabel(context.packageManager).toString() })
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setAutoCancel(true)
                .setContentIntent(openApp)
                .build()
        // The tag keeps these ids apart from the new-mail notifications; the counter lets several stand side by side.
        manager.notify(TAG, nextId(), notification)
    }

    companion object {
        const val CHANNEL_ID = "server_events"
        private const val TAG = "server_event"
        private const val SLOTS = 8
        private var counter = 0

        @Synchronized
        private fun nextId(): Int = counter++ % SLOTS
    }
}

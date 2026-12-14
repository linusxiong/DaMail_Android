package app.damail.android.feature.settings.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.damail.android.feature.settings.R
import app.damail.android.core.ui.R as CoreR

/**
 * System notifications for new mail: one per thread (newest [MAX_INDIVIDUAL]) under a group summary
 * that carries the total. Tapping a thread opens it through an explicit, immutable PendingIntent
 * (docs/spec/security.md).
 */
class AndroidNewMailNotifier(context: Context, private val activity: ComponentName) : NewMailNotifier {
    private val context: Context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)

    /** Creating an existing channel only updates its name, so this also follows language changes. */
    fun ensureChannel() {
        manager.createNotificationChannel(
            NotificationChannelCompat
                .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.settings_channel_new_mail))
                .build(),
        )
    }

    override fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannelCompat(CHANNEL_ID)
        return channel == null || channel.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    @SuppressLint("MissingPermission") // canPost() covers POST_NOTIFICATIONS through areNotificationsEnabled()
    override fun show(mail: List<NewMail>) {
        if (mail.isEmpty() || !canPost()) return
        ensureChannel()
        val unknownSender = context.getString(R.string.settings_unknown_sender)
        val noSubject = context.getString(R.string.settings_no_subject)
        mail.take(MAX_INDIVIDUAL).forEach { item ->
            val id = notificationId(item.threadId)
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(CoreR.drawable.ic_mail)
                    .setContentTitle(item.sender.ifBlank { unknownSender })
                    .setContentText(item.subject.ifBlank { noSubject })
                    .setCategory(NotificationCompat.CATEGORY_EMAIL)
                    .setGroup(GROUP)
                    .setAutoCancel(true)
                    .setContentIntent(openThread(item.threadId, id))
                    .build()
            manager.notify(id, notification)
        }
        manager.notify(SUMMARY_ID, summary(mail, unknownSender, noSubject))
    }

    override fun clearAll() {
        manager.cancelAll()
    }

    private fun summary(mail: List<NewMail>, unknownSender: String, noSubject: String) = run {
        val title = context.resources.getQuantityString(R.plurals.settings_new_messages, mail.size, mail.size)
        val lines = NotificationCompat.InboxStyle().setBigContentTitle(title)
        mail.take(MAX_INDIVIDUAL).forEach { lines.addLine("${it.sender.ifBlank { unknownSender }}  ${it.subject.ifBlank { noSubject }}") }
        NotificationCompat
            .Builder(context, CHANNEL_ID)
            .setSmallIcon(CoreR.drawable.ic_mail)
            .setContentTitle(title)
            .setStyle(lines)
            .setCategory(NotificationCompat.CATEGORY_EMAIL)
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
    }

    private fun openThread(threadId: String, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        NotificationIntents.openThread(activity, threadId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CHANNEL_ID = "new_mail"
        private const val GROUP = "app.damail.android.NEW_MAIL"
        private const val SUMMARY_ID = 1
        private const val MAX_INDIVIDUAL = 5

        /** Stable per thread, so a thread notified twice replaces its own notification. Never equals [SUMMARY_ID]. */
        internal fun notificationId(threadId: String): Int = 2 + (threadId.hashCode() and 0x3fffffff)
    }
}

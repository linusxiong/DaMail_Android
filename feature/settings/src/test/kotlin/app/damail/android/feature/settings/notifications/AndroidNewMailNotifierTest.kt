package app.damail.android.feature.settings.notifications

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AndroidNewMailNotifierTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val activity = ComponentName(context.packageName, "app.damail.android.MainActivity")
    private lateinit var notifier: AndroidNewMailNotifier

    @Before
    fun setUp() {
        notifier = AndroidNewMailNotifier(context, activity)
        notifier.ensureChannel()
    }

    private val posted get() = shadowOf(manager).allNotifications

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    @Test
    fun `each new thread gets a notification under a group summary`() {
        notifier.show(listOf(NewMail("t1", "Alice", "Lunch"), NewMail("t2", "Bob", "Invoice")))
        assertEquals(3, posted.size)
        val summary = posted.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals("2 new messages", summary.title())
        val children = posted - summary
        assertEquals(setOf("Alice" to "Lunch", "Bob" to "Invoice"), children.map { it.title() to it.text() }.toSet())
        assertEquals(AndroidNewMailNotifier.CHANNEL_ID, children.first().channelId)
    }

    @Test
    fun `a single thread says new message in singular and falls back for blank sender and subject`() {
        notifier.show(listOf(NewMail("t1", "", "")))
        val summary = posted.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals("1 new message", summary.title())
        val child = posted.single { it !== summary }
        assertEquals("(unknown sender)", child.title())
        assertEquals("(no subject)", child.text())
    }

    @Test
    fun `tapping opens the thread through an explicit immutable PendingIntent`() {
        notifier.show(listOf(NewMail("thread-42", "Alice", "Lunch")))
        val child = posted.single { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        val pending = shadowOf(child.contentIntent)
        assertTrue(pending.isActivity)
        assertTrue(pending.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        val intent = pending.savedIntent
        assertEquals(activity, intent.component)
        assertEquals("thread-42", NotificationIntents.threadIdOf(intent))
    }

    @Test
    fun `at most five threads are listed individually but the summary counts them all`() {
        notifier.show((1..7).map { NewMail("t$it", "S$it", "Subject $it") })
        assertEquals(6, posted.size)
        assertEquals("7 new messages", posted.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }.title())
    }

    @Test
    fun `the same thread replaces its notification and ids never collide with the summary`() {
        notifier.show(listOf(NewMail("t1", "Alice", "First")))
        notifier.show(listOf(NewMail("t1", "Alice", "Second")))
        assertEquals(2, posted.size)
        assertEquals("Second", posted.single { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.text())
        assertNotEquals(1, AndroidNewMailNotifier.notificationId("t1"))
        assertTrue(AndroidNewMailNotifier.notificationId("anything") >= 2)
    }

    @Test
    fun `nothing is posted when the user blocks notifications`() {
        shadowOf(manager).setNotificationsEnabled(false)
        assertTrue(!notifier.canPost())
        notifier.show(listOf(NewMail("t1", "Alice", "Lunch")))
        assertTrue(posted.isEmpty())
    }

    @Test
    fun `clearing removes everything`() {
        notifier.show(listOf(NewMail("t1", "Alice", "Lunch")))
        notifier.clearAll()
        assertTrue(posted.isEmpty())
    }
}

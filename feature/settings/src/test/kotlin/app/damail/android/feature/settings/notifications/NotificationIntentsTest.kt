package app.damail.android.feature.settings.notifications

import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationIntentsTest {
    private val activity = ComponentName("app.damail.android", "app.damail.android.MainActivity")

    @Test
    fun `an intent built for a notification round-trips and is explicit`() {
        val intent = NotificationIntents.openThread(activity, "5f09e0c1-8002-4b34-abc6-49301e1ac2a7")
        assertEquals(activity, intent.component)
        assertEquals("5f09e0c1-8002-4b34-abc6-49301e1ac2a7", NotificationIntents.threadIdOf(intent))
    }

    @Test
    fun `ids with a colon are accepted`() {
        assertEquals("1:abcdef0123456789", NotificationIntents.threadIdOf(NotificationIntents.openThread(activity, "1:abcdef0123456789")))
    }

    @Test
    fun `other actions and missing extras are rejected`() {
        assertNull(NotificationIntents.threadIdOf(null))
        assertNull(NotificationIntents.threadIdOf(Intent(Intent.ACTION_VIEW).putExtra(NotificationIntents.EXTRA_THREAD_ID, "abc")))
        assertNull(NotificationIntents.threadIdOf(Intent(NotificationIntents.ACTION_OPEN_THREAD)))
        val wrongType = Intent(NotificationIntents.ACTION_OPEN_THREAD).putExtra(NotificationIntents.EXTRA_THREAD_ID, 42)
        assertNull(NotificationIntents.threadIdOf(wrongType))
    }

    @Test
    fun `malformed ids are rejected`() {
        assertFalse(NotificationIntents.isValidThreadId(""))
        assertFalse(NotificationIntents.isValidThreadId("has space"))
        assertFalse(NotificationIntents.isValidThreadId("line\nbreak"))
        assertFalse(NotificationIntents.isValidThreadId("é"))
        assertFalse(NotificationIntents.isValidThreadId("a".repeat(NotificationIntents.MAX_THREAD_ID_LENGTH + 1)))
        assertTrue(NotificationIntents.isValidThreadId("a".repeat(NotificationIntents.MAX_THREAD_ID_LENGTH)))
        val spaced = Intent(NotificationIntents.ACTION_OPEN_THREAD).putExtra(NotificationIntents.EXTRA_THREAD_ID, "a b")
        assertNull(NotificationIntents.threadIdOf(spaced))
    }
}

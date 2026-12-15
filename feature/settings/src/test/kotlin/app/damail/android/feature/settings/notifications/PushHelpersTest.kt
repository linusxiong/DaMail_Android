package app.damail.android.feature.settings.notifications

import app.damail.android.core.data.session.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PushHelpersTest {
    @Test
    fun `tapping the row depends on how many distributors are installed`() {
        assertEquals(PushTap.GetDistributor, pushTap(emptyList()))
        assertEquals(PushTap.Use("io.heckel.ntfy"), pushTap(listOf("io.heckel.ntfy")))
        assertEquals(PushTap.Pick, pushTap(listOf("io.heckel.ntfy", "org.example.other")))
    }

    @Test
    fun `the channel name carries the device model and stays short`() {
        assertEquals("DaMail Android · Pixel 9a", channelName("Pixel 9a"))
        assertEquals("DaMail Android · Pixel 9a", channelName("  Pixel 9a "))
        assertEquals("DaMail Android", channelName(""))
        assertEquals("DaMail Android · " + "m".repeat(40), channelName("m".repeat(100)))
    }

    @Test
    fun `the user key matches what the baseline uses`() {
        assertEquals("https://mail.example.com/#7", Session("https://mail.example.com/", 7, "alice").userKey())
    }

    @Test
    fun `the digest follows every part of the config and does not contain it`() {
        val base = app.damail.android.core.model.WebPushConfig("https://push.example.com/up/one", "P", "A")
        val digest = PushRegistrar.digestOf(base)
        assertEquals(64, digest.length)
        assertEquals(digest, PushRegistrar.digestOf(base.copy()))
        for (changed in listOf(base.copy(endpoint = "https://push.example.com/up/two"), base.copy(p256dh = "Q"), base.copy(auth = "B"))) {
            assertNotEquals(digest, PushRegistrar.digestOf(changed))
        }
    }
}

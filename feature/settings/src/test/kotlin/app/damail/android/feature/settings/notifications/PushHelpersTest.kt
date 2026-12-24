package app.damail.android.feature.settings.notifications

import app.damail.android.core.data.session.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PushHelpersTest {
    private val own = "app.damail.android"
    private val gcompat = "org.unifiedpush.distributor.fcm"
    private val ntfy = "io.heckel.ntfy"

    @Test
    fun `with Play services the app is its own distributor`() {
        assertEquals(own, chooseDistributor(saved = null, own = own, builtIn = true) { null })
        assertEquals(own, chooseDistributor(saved = own, own = own, builtIn = true) { ntfy })
    }

    @Test
    fun `gCompat-UP is replaced by the built-in distributor, saved or default`() {
        assertEquals(own, chooseDistributor(saved = gcompat, own = own, builtIn = true) { gcompat })
        assertEquals(own, chooseDistributor(saved = null, own = own, builtIn = true) { gcompat })
    }

    @Test
    fun `another distributor the user chose or has as the default stays`() {
        assertEquals(ntfy, chooseDistributor(saved = ntfy, own = own, builtIn = true) { gcompat })
        assertEquals(ntfy, chooseDistributor(saved = null, own = own, builtIn = true) { ntfy })
    }

    @Test
    fun `without Play services only other apps count`() {
        assertEquals(null, chooseDistributor(saved = null, own = own, builtIn = false) { null })
        assertEquals(ntfy, chooseDistributor(saved = null, own = own, builtIn = false) { ntfy })
        assertEquals(gcompat, chooseDistributor(saved = gcompat, own = own, builtIn = false) { ntfy })
    }

    @Test
    fun `the choices start with the built-in one and leave out gCompat-UP next to it`() {
        assertEquals(listOf(own), pushChoices(listOf(own), own))
        assertEquals(listOf(own, ntfy), pushChoices(listOf(ntfy, gcompat, own), own))
        assertEquals(listOf(ntfy, gcompat), pushChoices(listOf(ntfy, gcompat), own))
        assertEquals(emptyList<String>(), pushChoices(emptyList(), own))
    }

    @Test
    fun `tapping the row depends on what there is to choose`() {
        assertEquals(PushTap.None, pushTap(listOf(own), own))
        assertEquals(PushTap.GetDistributor, pushTap(emptyList(), own))
        assertEquals(PushTap.Link(ntfy), pushTap(listOf(ntfy), own))
        assertEquals(PushTap.Choose(listOf(own, ntfy)), pushTap(listOf(own, ntfy), own))
        assertEquals(PushTap.Choose(listOf(ntfy, gcompat)), pushTap(listOf(ntfy, gcompat), own))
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

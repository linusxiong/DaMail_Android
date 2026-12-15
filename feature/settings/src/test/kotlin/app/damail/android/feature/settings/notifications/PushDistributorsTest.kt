package app.damail.android.feature.settings.notifications

import android.content.Context
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PushDistributorsTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private fun installPlayServices() {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = PushDistributors.PLAY_SERVICES_PACKAGE })
    }

    @Test
    fun `no Play services means ntfy opens`() {
        assertFalse(PushDistributors.hasPlayServices(context))
        PushDistributors.openInstallPage(context)
        val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals("market://details?id=io.heckel.ntfy", opened.data.toString())
    }

    @Test
    fun `with Play services gCompat-UP opens`() {
        installPlayServices()
        assertTrue(PushDistributors.hasPlayServices(context))
        PushDistributors.openInstallPage(context)
        val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals("https://apt.izzysoft.de/fdroid/index/apk/org.unifiedpush.distributor.fcm", opened.data.toString())
        assertEquals(android.content.Intent.ACTION_VIEW, opened.action)
    }
}

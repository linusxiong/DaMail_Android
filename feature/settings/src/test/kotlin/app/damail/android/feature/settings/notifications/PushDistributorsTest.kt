package app.damail.android.feature.settings.notifications

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.unifiedpush.android.connector.UnifiedPush

/** The real connector library with the receivers of the merged manifest, so the built-in distributor has to be in it. */
@RunWith(RobolectricTestRunner::class)
class PushDistributorsTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private fun installPlayServices() {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = "com.google.android.gms" })
    }

    @Test
    fun `with Play services the app registers with itself and there is nothing to choose`() {
        installPlayServices()
        assertEquals(listOf(context.packageName), PushDistributors.choices(context))
        assertEquals(context.packageName, AndroidPushConnector(context).distributor())
        assertEquals(context.packageName, UnifiedPush.getSavedDistributor(context))
    }

    @Test
    fun `without Play services there is no distributor and ntfy opens`() {
        assertEquals(emptyList<String>(), PushDistributors.choices(context))
        assertNull(AndroidPushConnector(context).distributor())
        PushDistributors.openInstallPage(context)
        val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals("market://details?id=io.heckel.ntfy", opened.data.toString())
    }

    @Test
    fun `the link intent goes to the chosen app only`() {
        val intent = PushDistributors.linkIntent("io.heckel.ntfy")
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("unifiedpush://link", intent.data.toString())
        assertEquals("io.heckel.ntfy", intent.`package`)
    }
}

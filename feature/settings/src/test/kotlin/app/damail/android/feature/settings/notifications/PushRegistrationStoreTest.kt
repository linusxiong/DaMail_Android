package app.damail.android.feature.settings.notifications

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PushRegistrationStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store(scope: TestScope) =
        PushRegistrationStore(PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { File(tmp.root, "push.preferences_pb") })

    @Test
    fun `a registration round-trips and clear forgets it`() = runTest(UnconfinedTestDispatcher()) {
        val store = store(this)
        assertNull(store.load())
        val registration = PushRegistration("https://mail.example.com/#1", 42, "abc123")
        store.save(registration)
        assertEquals(registration, store.load())
        store.save(registration.copy(channelId = 43, distributor = "io.heckel.ntfy"))
        assertEquals(registration.copy(channelId = 43, distributor = "io.heckel.ntfy"), store.load())
        store.save(registration)
        assertNull(store.load()?.distributor)
        store.clear()
        assertNull(store.load())
    }
}

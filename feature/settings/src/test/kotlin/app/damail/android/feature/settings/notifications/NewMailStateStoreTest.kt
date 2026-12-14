package app.damail.android.feature.settings.notifications

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NewMailStateStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store(scope: TestScope) =
        NewMailStateStore(PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { File(tmp.root, "new_mail.preferences_pb") })

    @Test
    fun `state round-trips for the same user only`() = runTest(UnconfinedTestDispatcher()) {
        val store = store(this)
        assertNull(store.load("u1"))
        store.save("u1", NewMailState(7, listOf("a", "b:c")), checkedAtMillis = 1_000)
        assertEquals(NewMailState(7, listOf("a", "b:c")), store.load("u1"))
        assertNull(store.load("u2"))
    }

    @Test
    fun `clear forgets everything and the last check time follows`() = runTest(UnconfinedTestDispatcher()) {
        val store = store(this)
        store.lastCheckedAt.test {
            assertNull(awaitItem())
            store.save("u1", NewMailState(1, emptyList()), checkedAtMillis = 5)
            assertEquals(5L, awaitItem())
            store.clear()
            assertNull(awaitItem())
        }
        assertNull(store.load("u1"))
    }
}

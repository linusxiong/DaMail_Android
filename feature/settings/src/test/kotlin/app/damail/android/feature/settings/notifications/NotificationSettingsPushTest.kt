package app.damail.android.feature.settings.notifications

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import app.damail.android.core.data.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NotificationSettingsPushTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakePush : PushControl {
        override val state = MutableStateFlow(PushUiState())
        var refreshes = 0

        override fun refresh() {
            refreshes++
        }

        val used = ArrayList<String>()

        override fun use(distributor: String) {
            used += distributor
        }

        override suspend fun beforeSignOut() = Unit
    }

    private fun TestScope.settings() = SettingsStore(
        PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(tmp.root, "s.preferences_pb")
        },
    )

    private fun TestScope.states() =
        NewMailStateStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tmp.root, "n.preferences_pb") })

    @Test
    fun `the push state reaches the screen state and refresh is forwarded`() = runTest(UnconfinedTestDispatcher()) {
        val push = FakePush()
        val vm = NotificationSettingsViewModel(settings(), states(), push)
        vm.state.test {
            var item = awaitItem()
            while (item.push.supported) item = awaitItem()
            assertFalse(item.push.supported)

            push.state.value = PushUiState(supported = true, distributor = "io.heckel.ntfy")
            while (!item.push.supported) item = awaitItem()
            assertEquals("io.heckel.ntfy", item.push.distributor)
        }
        vm.refreshPush()
        assertEquals(1, push.refreshes)
        vm.useDistributor("io.heckel.ntfy")
        assertEquals(listOf("io.heckel.ntfy"), push.used)
    }

    @Test
    fun `without the app wiring there is no push row`() = runTest(UnconfinedTestDispatcher()) {
        val vm = NotificationSettingsViewModel(settings(), states())
        vm.state.test {
            assertFalse(awaitItem().push.supported)
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(NoPushControl.state.value == PushUiState())
        val control: StateFlow<PushUiState> = NoPushControl.state
        assertEquals(PushUiState(), control.value)
    }
}

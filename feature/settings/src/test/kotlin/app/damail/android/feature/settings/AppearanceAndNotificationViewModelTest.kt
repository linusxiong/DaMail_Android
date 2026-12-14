package app.damail.android.feature.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.feature.settings.appearance.AppearanceViewModel
import app.damail.android.feature.settings.notifications.NewMailState
import app.damail.android.feature.settings.notifications.NewMailStateStore
import app.damail.android.feature.settings.notifications.NotificationSettingsViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AppearanceAndNotificationViewModelTest {
    @get:Rule val main = MainDispatcherRule(UnconfinedTestDispatcher())

    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.settingsStore() = SettingsStore(
        PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(tmp.root, "settings.preferences_pb")
        },
    )

    private fun TestScope.newMailStore() = NewMailStateStore(
        PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(tmp.root, "new_mail.preferences_pb")
        },
    )

    @Test
    fun `appearance changes are persisted and observed`() = runTest(main.dispatcher) {
        val vm = AppearanceViewModel(settingsStore())
        vm.settings.test {
            assertEquals(ThemeMode.System, awaitItem().themeMode)
            vm.setThemeMode(ThemeMode.Dark)
            val dark = awaitUntil { it.themeMode == ThemeMode.Dark }
            assertTrue(dark.dynamicColor)
            vm.setDynamicColor(false)
            assertFalse(awaitUntil { !it.dynamicColor }.dynamicColor)
        }
    }

    @Test
    fun `notification switch and last check time come from the stores`() = runTest(main.dispatcher) {
        val settings = settingsStore()
        val states = newMailStore()
        val vm = NotificationSettingsViewModel(settings, states)
        vm.state.test {
            val initial = awaitItem()
            assertTrue(initial.enabled)
            assertNull(initial.lastCheckedAt)

            vm.setEnabled(false)
            states.save("u", NewMailState(1, emptyList()), checkedAtMillis = 42)
            val updated = awaitUntil { !it.enabled && it.lastCheckedAt == 42L }
            assertFalse(updated.enabled)
        }
    }

    @Test
    fun `the one-time permission prompt is remembered`() = runTest(main.dispatcher) {
        val settings = settingsStore()
        assertFalse(settings.notificationPromptShown())
        settings.markNotificationPromptShown()
        assertTrue(settings.notificationPromptShown())
    }
}

/** DataStore does its file I/O off the test dispatcher, so wait for the item instead of advancing virtual time. */
private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
    while (true) {
        val item = awaitItem()
        if (predicate(item)) return item
    }
}

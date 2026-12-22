package app.damail.android.feature.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import app.damail.android.core.data.settings.SettingsStore
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.feature.settings.appearance.AppearanceViewModel
import app.damail.android.feature.settings.notifications.NewMailState
import app.damail.android.feature.settings.notifications.NewMailStateStore
import app.damail.android.feature.settings.notifications.NotificationSettingsViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
            // The plain miuix palette is the default; Monet and the pure black page are opt-in, blur is on.
            assertFalse(dark.dynamicColor)
            assertFalse(dark.pureBlack)
            assertTrue(dark.blur)
            assertEquals(0, dark.keyColor)
            vm.setDynamicColor(true)
            assertTrue(awaitUntil { it.dynamicColor }.dynamicColor)
            vm.setKeyColor(0xFF2196F3.toInt())
            assertEquals(0xFF2196F3.toInt(), awaitUntil { it.keyColor != 0 }.keyColor)
            vm.setPureBlack(true)
            assertTrue(awaitUntil { it.pureBlack }.pureBlack)
            vm.setBlur(false)
            assertFalse(awaitUntil { !it.blur }.blur)
            assertTrue("the inbox is split into categories by default", dark.mailCategories)
            vm.setMailCategories(false)
            assertFalse(awaitUntil { !it.mailCategories }.mailCategories)
        }
    }

    @Test
    fun `a store written by an older build still reads`() = runTest(main.dispatcher) {
        // The first builds stored dynamic_color (default on) and nothing else; unknown or missing keys must not crash.
        val file = File(tmp.root, "old.preferences_pb")
        val raw = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        raw.edit {
            it[booleanPreferencesKey("dynamic_color")] = true
            it[stringPreferencesKey("theme_mode")] = "Retired"
            it[stringPreferencesKey("some_future_key")] = "x"
        }
        val settings = SettingsStore(raw).settings.first()
        assertTrue(settings.dynamicColor)
        assertEquals(ThemeMode.System, settings.themeMode)
        assertTrue(settings.blur)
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

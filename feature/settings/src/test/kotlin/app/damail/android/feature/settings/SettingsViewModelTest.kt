package app.damail.android.feature.settings

import app.cash.turbine.test
import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.feature.settings.language.AppLanguage
import app.damail.android.feature.settings.language.FakeLanguage
import app.damail.android.feature.settings.language.LanguageSetting
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val session =
        MutableStateFlow<SessionState>(SessionState.SignedIn(Session("https://mail.example.com:8443/damail/", 1, "alice")))
    private val settings = MutableStateFlow(AppSettings())
    private val language = FakeLanguage()
    private var signedOut = 0

    private fun TestScope.vm() = SettingsViewModel(
        sessions = session,
        settings = settings,
        language = LanguageSetting(language, {}, this, main.dispatcher),
        signOutAction = { signedOut++ },
        appScope = this,
    )

    @Test
    fun `state combines the session, the settings and the platform language`() = runTest(main.dispatcher) {
        language.language = AppLanguage.ZhCn
        val vm = vm()
        vm.refreshLanguage()
        vm.state.test {
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertEquals(AccountInfo("alice", "mail.example.com:8443/damail"), state.account)
            assertEquals(AppLanguage.ZhCn, state.language)
            assertEquals(ThemeMode.System, state.themeMode)
            assertTrue("the inbox is split into categories by default", state.mailCategories)
            settings.value = AppSettings(themeMode = ThemeMode.Dark, notifications = false, mailCategories = false)
            advanceUntilIdle()
            val updated = expectMostRecentItem()
            assertEquals(ThemeMode.Dark, updated.themeMode)
            assertFalse(updated.notifications)
            assertFalse(updated.mailCategories)
        }
    }

    @Test
    fun `signing out runs on the app scope`() = runTest(main.dispatcher) {
        val vm = vm()
        vm.signOut()
        advanceUntilIdle()
        assertEquals(1, signedOut)
    }

    @Test
    fun `signed-out session has no account`() = runTest(main.dispatcher) {
        session.value = SessionState.SignedOut
        val vm = vm()
        vm.state.test {
            advanceUntilIdle()
            assertNull(expectMostRecentItem().account)
        }
    }

    @Test
    fun `host display drops the scheme and keeps a custom port and path`() {
        assertEquals("mail.example.com", displayHost("https://mail.example.com/"))
        assertEquals("mail.example.com", displayHost("https://mail.example.com:443/"))
        assertEquals("127.0.0.1:18787", displayHost("http://127.0.0.1:18787/"))
        assertEquals("mail.example.com/damail", displayHost("https://mail.example.com/damail/"))
        assertEquals("not a url", displayHost("not a url"))
    }
}

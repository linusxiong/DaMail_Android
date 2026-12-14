package app.damail.android.feature.settings

import app.cash.turbine.test
import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.language.AppLanguage
import app.damail.android.feature.settings.language.AppLanguageController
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
import java.io.IOException
import java.util.Locale

private class FakeLanguage(var language: AppLanguage = AppLanguage.System, override val perApp: Boolean = true) : AppLanguageController {
    val applied = ArrayList<AppLanguage>()
    var device: Locale = Locale.US

    override fun current() = language

    override fun apply(language: AppLanguage) {
        applied += language
        this.language = language
    }

    override fun systemLocale() = device
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val session =
        MutableStateFlow<SessionState>(SessionState.SignedIn(Session("https://mail.example.com:8443/damail/", 1, "alice")))
    private val settings = MutableStateFlow(AppSettings())
    private val language = FakeLanguage()
    private val savedLocales = ArrayList<String>()
    private var saveFailure: Throwable? = null
    private var signedOut = 0

    private fun TestScope.vm() = SettingsViewModel(
        sessions = session,
        settings = settings,
        language = language,
        serverLocale = {
            saveFailure?.let { throw it }
            savedLocales += it
        },
        signOutAction = { signedOut++ },
        appScope = this,
        ioDispatcher = main.dispatcher,
    )

    @Test
    fun `state combines the session, the settings and the platform language`() = runTest(main.dispatcher) {
        language.language = AppLanguage.ZhCn
        val vm = vm()
        vm.state.test {
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertEquals(AccountInfo("alice", "mail.example.com:8443/damail"), state.account)
            assertEquals(AppLanguage.ZhCn, state.language)
            assertEquals(ThemeMode.System, state.themeMode)
            settings.value = AppSettings(themeMode = ThemeMode.Dark, notifications = false)
            advanceUntilIdle()
            val updated = expectMostRecentItem()
            assertEquals(ThemeMode.Dark, updated.themeMode)
            assertFalse(updated.notifications)
        }
    }

    @Test
    fun `changing the language applies it locally and saves the resolved locale on the server`() = runTest(main.dispatcher) {
        val vm = vm()
        vm.setLanguage(AppLanguage.ZhCn)
        advanceUntilIdle()
        assertEquals(listOf(AppLanguage.ZhCn), language.applied)
        assertEquals(listOf("zh-CN"), savedLocales)

        language.device = Locale.SIMPLIFIED_CHINESE
        vm.setLanguage(AppLanguage.System)
        advanceUntilIdle()
        assertEquals(listOf("zh-CN", "zh-CN"), savedLocales)

        vm.setLanguage(AppLanguage.En)
        advanceUntilIdle()
        assertEquals(listOf("zh-CN", "zh-CN", "en"), savedLocales)
    }

    @Test
    fun `choosing the current language does nothing`() = runTest(main.dispatcher) {
        val vm = vm()
        vm.setLanguage(AppLanguage.System)
        advanceUntilIdle()
        assertTrue(language.applied.isEmpty())
        assertTrue(savedLocales.isEmpty())
    }

    @Test
    fun `a failed server save is reported but the app language stays changed`() = runTest(main.dispatcher) {
        saveFailure = DamailException.Network(IOException("offline"))
        val vm = vm()
        vm.state.test {
            vm.setLanguage(AppLanguage.En)
            advanceUntilIdle()
            assertTrue(expectMostRecentItem().localeSaveFailed)
            assertEquals(listOf(AppLanguage.En), language.applied)
            vm.consumeLocaleSaveFailed()
            advanceUntilIdle()
            assertFalse(expectMostRecentItem().localeSaveFailed)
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

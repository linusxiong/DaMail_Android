package app.damail.android.feature.settings.ui

import android.app.LocaleManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.settings.SettingsTab
import app.damail.android.feature.settings.about.AboutScreen
import app.damail.android.feature.settings.about.LicensesScreen
import app.damail.android.feature.settings.appearance.AppearanceScreen
import app.damail.android.feature.settings.mailboxes.MailboxesScreen
import app.damail.android.feature.settings.notifications.NotificationSettingsScreen
import app.damail.android.feature.settings.web.WebPagesScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.navBackStackOf

/**
 * Smoke tests for the settings screens inside the real theme, graph and navigator: they catch missing
 * CompositionLocals and crashes on first composition (there is no emulator in CI), and cover the few
 * interactions that change state. Layout is not asserted.
 */
// A tall screen so lazy lists compose every row.
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class SettingsScreensTest {
    @get:Rule val compose = createComposeRule()

    private val graph = AppGraph(RuntimeEnvironment.getApplication(), isDebug = false, versionName = "0.0.0-test")
    private val backStack = navBackStackOf(Route.Main)
    private val navigator = Navigator(backStack)

    /** The stored settings, read on a background thread so the test can poll without blocking the UI thread. */
    private fun storedSettings(): AppSettings = runBlocking(Dispatchers.Default) { graph.settingsStore.settings.first() }

    /**
     * [rootScaffold] mimics MainScreen, whose Scaffold hosts the tab's dialog; pushed pages have no
     * outer Scaffold and rely on their own PageScaffold to host popups.
     */
    private fun show(rootScaffold: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides navigator) {
                DamailTheme { if (rootScaffold) Scaffold { content() } else content() }
            }
        }
    }

    private fun signIn() = runBlocking { graph.sessionStore.save(Session("https://mail.example.com/", 1, "alice")) }

    @Test
    fun `settings tab lists the entries and navigates`() {
        signIn()
        show(rootScaffold = true) { SettingsTab(bottomInset = Dp.Hairline) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("alice").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("mail.example.com").assertIsDisplayed()
        listOf("Mail accounts", "Appearance", "Language", "Notifications", "Open on web", "About DaMail", "Sign out").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithText("Appearance").performClick()
        compose.onNodeWithText("Open on web").performClick()
        assertEquals(listOf<Any>(Route.Main, Route.Appearance, Route.WebPages), backStack.toList())
    }

    @Test
    fun `sign out asks first and only then signs out`() {
        signIn()
        show(rootScaffold = true) { SettingsTab(bottomInset = Dp.Hairline) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("alice").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Sign out").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Cancel").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(graph.session.state.value is SessionState.SignedIn)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertTrue(graph.session.state.value is SessionState.SignedIn)

        compose.onNodeWithText("Sign out").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Sign out").fetchSemanticsNodes().size > 1 }
        compose.onAllNodesWithText("Sign out").fetchSemanticsNodes().indices.last().let {
            compose.onAllNodesWithText("Sign out")[it].performClick()
        }
        compose.waitUntil(5_000) { graph.session.state.value is SessionState.SignedOut }
    }

    @Test
    fun `choosing a language sets the per-app locale`() {
        val locales = RuntimeEnvironment.getApplication().getSystemService(LocaleManager::class.java)
        show(rootScaffold = true) { SettingsTab(bottomInset = Dp.Hairline) }
        compose.onNodeWithText("Language").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("简体中文").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("简体中文").performClick()
        compose.waitForIdle()
        assertEquals("zh-CN", locales.applicationLocales.toLanguageTags())
    }

    @Test
    fun `appearance switch persists monet and reveals its options`() {
        show { AppearanceScreen() }
        compose.onNodeWithText("Mode").assertIsDisplayed()
        compose.onAllNodesWithText("Key color").assertCountEquals(0)
        compose.onNodeWithText("Monet").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { storedSettings().dynamicColor }
        compose.onNodeWithText("Key color").assertIsDisplayed()
        compose.onNodeWithText("Pure black").assertIsDisplayed()
    }

    @Test
    fun `appearance key color and blur are persisted`() {
        show { AppearanceScreen() }
        compose.onNodeWithText("Monet").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Key color").fetchSemanticsNodes().isNotEmpty() }
        // Let the reveal animation finish before tapping a swatch inside it.
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Blue").performClick()
        awaitStored { it.keyColor == 0xFF2196F3.toInt() }
        compose.onNodeWithText("Blur").performClick()
        awaitStored { !it.blur }
    }

    /** Polls the store, letting the UI thread idle between reads (the write lands on a background thread). */
    private fun awaitStored(timeoutMs: Long = 15_000, predicate: (AppSettings) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate(storedSettings())) {
            check(System.currentTimeMillis() < deadline) { "the store never reached the expected state: ${storedSettings()}" }
            compose.waitForIdle()
            Thread.sleep(50)
        }
    }

    @Test
    fun `appearance mode dropdown opens on a pushed page and applies the choice`() {
        show { AppearanceScreen() }
        compose.onNodeWithText("Mode").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Dark").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Dark").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { storedSettings().themeMode == ThemeMode.Dark }
    }

    @Test
    fun `notification switch turns the setting off`() {
        show { NotificationSettingsScreen() }
        compose.onNodeWithText("New mail").assertIsDisplayed()
        compose.onNodeWithText("System notification settings").assertIsDisplayed()
        compose.onNodeWithText("New mail").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { !storedSettings().notifications }
    }

    @Test
    fun `about shows the version and the project links`() {
        show { AboutScreen() }
        compose.onNodeWithText("Version 0.0.0-test").assertIsDisplayed()
        compose.onNodeWithText("GitHub").assertIsDisplayed()
        compose.onNodeWithText("Open-source licenses").assertIsDisplayed()
        compose.onNodeWithText("Open-source licenses").performClick()
        assertEquals(Route.Licenses, backStack.last())
    }

    @Test
    fun `licenses and web pages render their lists`() {
        show { LicensesScreen() }
        compose.onNodeWithText("OkHttp").assertIsDisplayed()
    }

    @Test
    fun `web pages list the groups`() {
        show { WebPagesScreen() }
        compose.onNodeWithText("Models").assertIsDisplayed()
    }

    @Test
    fun `mailboxes without a server shows an error with retry`() {
        show { MailboxesScreen() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Retry").fetchSemanticsNodes().isNotEmpty() }
        assertFalse(compose.onAllNodesWithText("Network unavailable").fetchSemanticsNodes().isEmpty())
    }
}

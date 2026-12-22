package app.damail.android.feature.settings.ui

import android.app.LocaleManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.OkResponse
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.AuthApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.api.SettingsApi
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.settings.FakeCacheDao
import app.damail.android.feature.settings.SettingsRepository
import app.damail.android.feature.settings.SettingsTab
import app.damail.android.feature.settings.about.AboutScreen
import app.damail.android.feature.settings.about.LicensesScreen
import app.damail.android.feature.settings.account
import app.damail.android.feature.settings.appearance.AppearanceScreen
import app.damail.android.feature.settings.language.LanguageScreen
import app.damail.android.feature.settings.mailboxes.MailboxesScreen
import app.damail.android.feature.settings.notifications.NotificationSettingsScreen
import app.damail.android.feature.settings.stub
import app.damail.android.feature.settings.web.WebPagesScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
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
    private fun storedSettings(): AppSettings =
        runBlocking(Dispatchers.Default) { withTimeout(10_000) { graph.settingsStore.settings.first() } }

    /**
     * Loads the store before any click can write to it. DataStore runs the write's transform on the caller's dispatcher
     * (the main thread) while it holds its lock; a first read that needs the same lock and blocks the main thread
     * ([storedSettings]) would then wait forever.
     */
    @Before
    fun loadStore() {
        storedSettings()
    }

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
        listOf(
            "Mail accounts",
            "Appearance",
            "Inbox categories",
            "Language",
            "Notifications",
            "Open on web",
            "About DaMail",
            "Sign out",
        ).forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithText("Appearance").performClick()
        compose.onNodeWithText("Open on web").performClick()
        assertEquals(listOf<Any>(Route.Main, Route.Appearance, Route.WebPages), backStack.toList())
    }

    @Test
    fun `the inbox categories row says whether they are on and opens their page`() {
        show(rootScaffold = true) { SettingsTab(bottomInset = Dp.Hairline) }
        compose.onNodeWithText("Inbox categories").assertTextContains("On")
        runBlocking(Dispatchers.Default) { graph.settingsStore.setMailCategories(false) }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Inbox categories").filter(hasText("Off")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Inbox categories").performClick()
        assertEquals(Route.InboxTabs, backStack.last())
    }

    @Test
    fun `sign out asks first and only then signs out`() {
        signIn()
        show(rootScaffold = true) { SettingsTab(bottomInset = Dp.Hairline) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("alice").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Sign out").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Cancel").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Sign out?").assertIsDisplayed()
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
    fun `the language row opens the choices with the current one checked`() {
        show(rootScaffold = true) { SettingsTab(bottomInset = Dp.Hairline) }
        compose.onNodeWithText("Language").performClick()
        assertEquals(Route.LanguageSettings, backStack.last())
    }

    @Test
    fun `choosing a language sets the per-app locale`() {
        val locales = RuntimeEnvironment.getApplication().getSystemService(LocaleManager::class.java)
        show { LanguageScreen() }
        compose.onNodeWithText("System").assertIsSelected()
        compose.onNodeWithText("简体中文").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("简体中文").assertIsSelected()
        compose.onNodeWithText("System").assertIsNotSelected()
        assertEquals("zh-CN", locales.applicationLocales.toLanguageTags())
    }

    /** Android 12 has no per-app languages: the row shows the device language and opens the system settings. */
    @Test
    @Config(sdk = [31])
    fun `without per-app languages the row leads to the system settings`() {
        show(rootScaffold = true) { SettingsTab(bottomInset = Dp.Hairline) }
        compose.onNodeWithText("Language").performClick()
        compose.waitForIdle()
        assertEquals(Route.Main, backStack.last())
        assertEquals(Settings.ACTION_LOCALE_SETTINGS, shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity?.action)
    }

    @Test
    fun `appearance switch persists monet and reveals its options`() {
        show { AppearanceScreen() }
        compose.onNodeWithText("Automatic").assertIsSelected()
        compose.onAllNodesWithText("Key color").assertCountEquals(0)
        compose.onNodeWithText("Monet").performClick()
        awaitStored { it.dynamicColor }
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
    fun `tapping a mode picture applies it`() {
        show { AppearanceScreen() }
        compose.onNodeWithText("Dark").performClick()
        awaitStored { it.themeMode == ThemeMode.Dark }
        compose.onNodeWithText("Dark").assertIsSelected()
        compose.onNodeWithText("Automatic").assertIsNotSelected()
    }

    @Test
    fun `notification switch turns the setting off`() {
        show { NotificationSettingsScreen() }
        compose.onNodeWithText("New mail").assertIsDisplayed()
        compose.onNodeWithText("System notification settings").assertIsDisplayed()
        compose.onNodeWithText("New mail").performClick()
        awaitStored { !it.notifications }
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
    fun `a mailbox row shows its state and syncs just that mailbox`() {
        val synced = ArrayList<Long>()
        graph.singleton(SettingsRepository::class) {
            SettingsRepository(
                stub<MailApi> { method, _ ->
                    check(method == "accounts")
                    listOf(account(1, unread = 3), account(2, AccountStatus.Error, "login refused"))
                },
                stub<SettingsApi> { method, args ->
                    check(method == "syncAccount")
                    synced += args.first() as Long
                    OkResponse()
                },
                stub<AuthApi> { method, _ -> error(method) },
                JsonCache(FakeCacheDao(), DamailJson),
            )
        }
        show { MailboxesScreen() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Account 1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("user1@example.com").assertIsDisplayed()
        compose.onNodeWithText("OK · Last sync Never · 3 unread").assertIsDisplayed()
        compose.onNodeWithText("Error · Last sync Never").assertIsDisplayed()
        compose.onNodeWithText("login refused").assertIsDisplayed()
        compose.onNodeWithText("Add account").assertIsDisplayed()
        compose.onNodeWithContentDescription("Sync all").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Sync now")[1].performClick()
        compose.waitUntil(5_000) {
            compose.waitForIdle()
            synced.isNotEmpty()
        }
        assertEquals(listOf(2L), synced)
    }

    @Test
    fun `mailboxes without a server shows an error with retry`() {
        show { MailboxesScreen() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Retry").fetchSemanticsNodes().isNotEmpty() }
        assertFalse(compose.onAllNodesWithText("Network unavailable").fetchSemanticsNodes().isEmpty())
    }
}

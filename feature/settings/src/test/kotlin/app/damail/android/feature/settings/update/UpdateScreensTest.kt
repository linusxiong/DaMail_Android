package app.damail.android.feature.settings.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.LatestRelease
import app.damail.android.core.model.UpdateStatus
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
import app.damail.android.feature.settings.about.AboutScreen
import app.damail.android.feature.settings.stub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import java.io.IOException

/** The parts of the interface a debug build never shows by itself: this app's own update, and a server that looks for its own. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class UpdateScreensTest {
    @get:Rule val compose = createComposeRule()

    private val graph = AppGraph(RuntimeEnvironment.getApplication(), isDebug = false, versionName = "1.1.0")
    private val backStack = navBackStackOf(Route.Main)
    private val prefs = AppUpdaterTest.FakePrefs()
    private val release = AppRelease(
        versionName = "1.2.0",
        versionCode = 10200,
        apkUrl = "https://repo.example.com/repo/app_10200.apk",
        size = 4,
        sha256 = "a".repeat(64),
        whatsNew = mapOf("en-US" to "- First change\n- Second change"),
    )

    @Before
    fun setUp() {
        graph.singleton(SettingsRepository::class) {
            SettingsRepository(
                stub<MailApi> { method, _ -> error(method) },
                stub<SettingsApi> { method, _ ->
                    check(method == "updates")
                    UpdateStatus(enabled = true, latest = LatestRelease(tag = "v9.8.7", url = "https://example.com/release"))
                },
                stub<AuthApi> { method, _ -> error(method) },
                JsonCache(FakeCacheDao(), DamailJson),
            )
        }
    }

    /** Creates the updater here, not in [setUp]: it reads the saved check once, when it is created. */
    private fun show(content: @Composable () -> Unit) {
        val platform = AppUpdaterTest.FakePlatform()
        graph.singleton(AppUpdater::class) {
            AppUpdater(
                UpdateConfig("https://repo.example.com/repo/index-v2.json", platform.signer),
                platform,
                { release },
                { _, _ -> throw IOException("offline") },
                prefs,
                graph.appScope,
            )
        }
        compose.setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides Navigator(backStack)) {
                DamailTheme { Scaffold { content() } }
            }
        }
    }

    /** Idles in every round: a click only takes effect once the main thread's queue has run. */
    private fun waitFor(text: String) = compose.waitUntil(15_000) {
        compose.waitForIdle()
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `the new version dialog is answered with later`() {
        show { UpdatePrompt() }
        waitFor("New version 1.2.0")
        compose.onNodeWithText("- First change\n- Second change").assertIsDisplayed()
        compose.onNodeWithText("Later").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { prefs.dismissedCode == 10200L }
        assertEquals(Route.Main, backStack.last())
    }

    @Test
    fun `update in the dialog starts the update and shows the about page`() {
        show { UpdatePrompt() }
        waitFor("New version 1.2.0")
        compose.onNodeWithText("Update").performClick()
        compose.waitForIdle()
        assertEquals(Route.About, backStack.last())
    }

    @Test
    fun `about shows both the app's update and the server's`() {
        prefs.check = System.currentTimeMillis() to release
        show { AboutScreen() }
        waitFor("Update to 1.2.0")
        compose.onNodeWithText("- First change\n- Second change").assertIsDisplayed()
        compose.onNodeWithText("Check for updates automatically").assertIsOn()
        waitFor("v9.8.7")
        compose.onNodeWithText("Latest server version").assertIsDisplayed()
        compose.onNodeWithContentDescription("See what's new").assertExists()
        assertTrue(compose.onAllNodesWithText("Check for server updates").fetchSemanticsNodes().size == 1)
        compose.onNodeWithText("Update to 1.2.0").performClick()
        waitFor("Download failed")
    }
}

package app.damail.android.feature.mail.tabs

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.mail.data.MailRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavBackStack

internal typealias TabsRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/** The real page and view model on a scripted API, over a stored list of tabs. */
internal class TabsPage(private val compose: TabsRule, route: Route, api: TabsMailApi = TabsMailApi()) {
    val graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
    val navigator = Navigator(
        NavBackStack().also {
            it.add(Route.Main)
            it.add(route)
        },
    )

    init {
        graph.singleton(MailRepository::class) { repository(api) }
        // Before any click writes: a first read that blocks the main thread waits for the write, and the write for it.
        stored()
    }

    fun show(page: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides navigator) {
                DamailTheme { Scaffold { page() } }
            }
        }
    }

    fun stored(): AppSettings = runBlocking(Dispatchers.Default) { withTimeout(10_000) { graph.settingsStore.settings.first() } }

    fun store(block: suspend (app.damail.android.core.data.settings.SettingsStore) -> Unit) =
        runBlocking(Dispatchers.Default) { withTimeout(10_000) { block(graph.settingsStore) } }

    /** View model and settings store work on other threads: let the main looper run between looks. */
    fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "still waiting for $what" }
            compose.waitForIdle()
            Thread.sleep(20)
        }
    }

    fun awaitText(text: String) = await(text) { count(text) > 0 }

    fun awaitGone(text: String) = await("no $text") { count(text) == 0 }

    fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    fun button(text: String): SemanticsNodeInteraction = compose.onNode(hasClickAction() and hasText(text))
}

package app.damail.android.feature.mail.mailboxes

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.MailView
import app.damail.android.core.network.DamailJson
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.mail.FakeCacheDao
import app.damail.android.feature.mail.MailTab
import app.damail.android.feature.mail.data.MailRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavBackStack

/**
 * The mail tab as the user meets it: rows open lists, sections fold, and Edit chooses the smart mailboxes. The real
 * screen and view model on a scripted API (the repository is registered in the graph beforehand). Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp-xxhdpi")
class MailboxesScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = NavMailApi()
    private lateinit var graph: AppGraph
    private val navigator = Navigator(NavBackStack().also { it.add(Route.Main) })

    @Before fun setUp() {
        graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), isDebug = false, versionName = "test")
        graph.singleton(MailRepository::class) { MailRepository(api, SyncActionsApi(), JsonCache(FakeCacheDao(), DamailJson)) }
    }

    private fun show() {
        compose.setContent {
            CompositionLocalProvider(LocalAppGraph provides graph, LocalNavigator provides navigator) {
                DamailTheme { Scaffold { MailTab(bottomInset = 0.dp) } }
            }
        }
        waitForText("Flagged")
        waitForText("Labels")
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** View model and settings store work on other threads: let the main looper run between looks. */
    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "still waiting for $what" }
            compose.waitForIdle()
            Thread.sleep(20)
        }
    }

    private fun waitForText(text: String) = await(text) { count(text) > 0 }

    private fun waitForGone(text: String) = await("no $text") { count(text) == 0 }

    private fun tapText(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun check(text: String) = compose.onNode(isToggleable() and hasText(text))

    private fun storedHidden() = runBlocking(Dispatchers.Default) { graph.settingsStore.settings.first().hiddenMailboxes }

    private fun opened() = navigator.current()

    @Test fun `a row opens its list and drafts open the outbox`() {
        show()
        tapText("Flagged")
        assertEquals(Route.Mailbox(MailFilter(view = MailView.Starred)), opened())
        tapText("All Inboxes")
        assertEquals(Route.Mailbox(MailFilter()), opened())
        tapText("Drafts & Outbox")
        assertEquals(Route.Outbox, opened())
    }

    @Test fun `a section unfolds to its folders and folds again`() {
        show()
        assertEquals(0, count("Projects"))
        // "Work" is the inbox row in the first card and the title of the section.
        compose.onAllNodesWithText("Work")[1].performClick()
        waitForText("Projects")
        assertEquals("nothing was opened", Route.Main, opened())
        tapText("Atlas")
        assertEquals(Route.Mailbox(MailFilter(view = null, folderId = 12)), opened())
        compose.onAllNodesWithText("Work")[1].performClick()
        waitForGone("Projects")
    }

    @Test fun `labels and categories unfold to their searches`() {
        show()
        tapText("Labels")
        waitForText("Invoices")
        tapText("Invoices")
        assertEquals(Route.Mailbox(MailFilter(view = MailView.All, query = "label:Invoices")), opened())
        tapText("Categories")
        waitForText("Receipts")
        tapText("Receipts")
        assertEquals(Route.Mailbox(MailFilter(view = MailView.All, query = "category:receipts")), opened())
    }

    @Test fun `a single mailbox shows its folders at once`() {
        api.accountCount = 1
        show()
        waitForText("Projects")
        assertEquals(0, count("All Inboxes"))
    }

    @Test fun `a failed mailbox carries a warning`() {
        show()
        compose.onNodeWithContentDescription("Sync failed", useUnmergedTree = true).assertExists()
    }

    @Test fun `edit hides a smart mailbox, keeps the inbox and remembers the choice`() {
        show()
        tapText("Edit")
        waitForText("Done")
        check("All Inboxes").assertIsOn().assertIsNotEnabled()
        check("Risky").assertIsOn().assertIsEnabled()
        tapText("Risky")
        check("Risky").assertIsOff()
        assertEquals("a tap while editing opens nothing", Route.Main, opened())
        tapText("Done")
        waitForGone("Risky")
        waitForText("Edit")
        await("the stored choice") { storedHidden() == setOf("view:risky") }

        tapText("Edit")
        waitForText("Risky")
        check("Risky").assertIsOff()
        tapText("Risky")
        tapText("Done")
        assertEquals(1, count("Risky"))
        await("the stored choice") { storedHidden().isEmpty() }
    }

    @Test fun `back leaves edit mode`() {
        show()
        tapText("Edit")
        waitForText("Done")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitForText("Edit")
        assertTrue(!compose.activity.isFinishing)
    }
}

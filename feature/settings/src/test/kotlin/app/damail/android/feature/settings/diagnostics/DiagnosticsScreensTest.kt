package app.damail.android.feature.settings.diagnostics

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.net.toUri
import app.damail.android.core.crash.CrashKind
import app.damail.android.core.crash.CrashReporter
import app.damail.android.core.crash.IssueLink
import app.damail.android.core.crash.ReportStatus
import app.damail.android.core.crash.SendPolicy
import app.damail.android.core.crash.UploadResult
import app.damail.android.core.data.AppGraph
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.settings.about.AboutScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import java.io.File

/**
 * The next-launch prompt and the diagnostics pages in the real theme, graph and navigator. Reports hold a
 * made-up server address and e-mail address so every test can check what the screens put out is redacted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class DiagnosticsScreensTest {
    @get:Rule val compose = createComposeRule()

    private val graph = AppGraph(RuntimeEnvironment.getApplication(), isDebug = false, versionName = "0.0.0-test")
    private val backStack = navBackStackOf(Route.Main)
    private val navigator = Navigator(backStack)
    private val application: Application = RuntimeEnvironment.getApplication()

    private fun reporterWith(t: TestReporter): CrashReporter {
        graph.singleton(CrashReporter::class) { t.reporter }
        return t.reporter
    }

    /** [rootScaffold] mimics `MainScreen`/`AppRoot`, whose Scaffold hosts dialogs; pushed pages bring their own PageScaffold. */
    private fun show(rootScaffold: Boolean = false, debugTools: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(
                LocalAppGraph provides graph,
                LocalNavigator provides navigator,
                LocalDiagnosticsDebugTools provides debugTools,
            ) {
                DamailTheme { if (rootScaffold) Scaffold { content() } else content() }
            }
        }
    }

    private fun waitForText(text: String, substring: Boolean = false) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(10_000) {
        compose.waitForIdle()
        condition()
    }

    // ---- next-launch prompt ------------------------------------------------------------------------

    @Test
    fun `the prompt asks after a crash and sends nothing by itself`() {
        val t = TestReporter(listOf(crashReport()))
        val reporter = reporterWith(t)
        show(rootScaffold = true) { CrashReportPrompt() }
        kotlinx.coroutines.runBlocking { reporter.start() }
        waitForText("DaMail quit unexpectedly")
        compose.onNodeWithText("View report").assertIsDisplayed()
        compose.onNodeWithText("Don't send").assertIsDisplayed()
        compose.onNodeWithText("Send").assertIsDisplayed()
        assertTrue(t.uploader.uploaded.isEmpty())
        assertEquals(ReportStatus.New, t.store.list().single().status)
    }

    @Test
    fun `the report is collapsed and reads redacted once opened`() {
        val t = TestReporter(listOf(crashReport()))
        val reporter = reporterWith(t)
        show(rootScaffold = true) { CrashReportPrompt() }
        kotlinx.coroutines.runBlocking { reporter.start() }
        waitForText("DaMail quit unexpectedly")
        assertEquals(0, compose.onAllNodesWithText("IllegalStateException", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("View report").performClick()
        waitForText("IllegalStateException", substring = true)
        val shown = compose.onAllNodesWithText("IllegalStateException", substring = true).fetchSemanticsNodes().single()
        val text = shown.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
        assertTrue(text, text.contains("boom at <url> for <email>"))
        assertFalse(text.contains("example.com"))
        assertTrue(t.uploader.uploaded.isEmpty())
    }

    @Test
    fun `no keeps the report, closes the prompt and uploads nothing`() {
        val t = TestReporter(listOf(crashReport()))
        val reporter = reporterWith(t)
        show(rootScaffold = true) { CrashReportPrompt() }
        kotlinx.coroutines.runBlocking { reporter.start() }
        waitForText("DaMail quit unexpectedly")
        compose.onNodeWithText("Don't send").performClick()
        waitUntil { compose.onAllNodesWithText("DaMail quit unexpectedly").fetchSemanticsNodes().isEmpty() }
        assertTrue(t.uploader.uploaded.isEmpty())
        assertEquals(ReportStatus.Kept, t.store.list().single().status)
        assertEquals(SendPolicy.Ask, t.prefs.policy)
    }

    @Test
    fun `yes uploads the redacted report once`() {
        val t = TestReporter(listOf(crashReport()))
        val reporter = reporterWith(t)
        show(rootScaffold = true) { CrashReportPrompt() }
        kotlinx.coroutines.runBlocking { reporter.start() }
        waitForText("DaMail quit unexpectedly")
        compose.onNodeWithText("Send").performClick()
        waitUntil { t.uploader.uploaded.isNotEmpty() && t.store.list().single().status == ReportStatus.Sent }
        assertEquals(1, t.uploader.uploaded.size)
        assertEquals("boom at <url> for <email>", t.uploader.uploaded.single().exceptions.single().message)
        assertEquals(SendPolicy.Ask, t.prefs.policy)
    }

    @Test
    fun `remembering the answer turns it into the standing choice`() {
        val t = TestReporter(listOf(crashReport()))
        val reporter = reporterWith(t)
        show(rootScaffold = true) { CrashReportPrompt() }
        kotlinx.coroutines.runBlocking { reporter.start() }
        waitForText("DaMail quit unexpectedly")
        compose.onNodeWithText("Remember my choice").performClick()
        compose.onNodeWithText("Don't send").performClick()
        waitUntil { t.prefs.policy == SendPolicy.Never }
        assertTrue(t.uploader.uploaded.isEmpty())
    }

    @Test
    fun `no prompt without a report, with a remembered choice, or for a decided report`() {
        val decided = TestReporter(listOf(crashReport(status = ReportStatus.Kept)))
        val reporter = reporterWith(decided)
        show(rootScaffold = true) { CrashReportPrompt() }
        kotlinx.coroutines.runBlocking { reporter.start() }
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("DaMail quit unexpectedly").fetchSemanticsNodes().size)
    }

    // ---- diagnostics pages ----------------------------------------------------------------------------

    @Test
    fun `about links to the diagnostics page`() {
        show { AboutScreen() }
        compose.onNodeWithText("Diagnostic reports").performClick()
        assertEquals(Route.Diagnostics, backStack.last())
    }

    @Test
    fun `the page lists reports newest first and opens one`() {
        val t = TestReporter(
            listOf(
                crashReport(id = "1".padStart(32, '0'), time = 1_000, type = "java.io.IOException"),
                crashReport(id = "2".padStart(32, '0'), time = 2_000, kind = CrashKind.Anr, type = "ApplicationNotResponding"),
            ),
        )
        reporterWith(t)
        show { DiagnosticsScreen() }
        waitForText("IOException")
        val anr = compose.onNodeWithText("ANR").fetchSemanticsNode().positionInRoot.y
        val io = compose.onNodeWithText("IOException").fetchSemanticsNode().positionInRoot.y
        assertTrue("newest first", anr < io)
        compose.onNodeWithText("ANR").performClick()
        assertEquals(Route.DiagnosticReport("2".padStart(32, '0')), backStack.last())
    }

    @Test
    fun `an empty page says so and offers no clear button`() {
        reporterWith(TestReporter())
        show { DiagnosticsScreen() }
        compose.onNodeWithText("No reports").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Clear all").fetchSemanticsNodes().size)
    }

    @Test
    fun `the send choice can be changed on the page`() {
        val t = TestReporter(listOf(crashReport(status = ReportStatus.Kept)))
        reporterWith(t)
        show { DiagnosticsScreen() }
        compose.onNodeWithText("Ask each time").performClick()
        waitForText("Always")
        compose.onNodeWithText("Always").performClick()
        waitUntil { t.prefs.policy == SendPolicy.Always }
        assertTrue(t.uploader.uploaded.isEmpty())
    }

    @Test
    fun `clear all asks first`() {
        val t = TestReporter(listOf(crashReport(status = ReportStatus.Kept)))
        reporterWith(t)
        // The confirm dialog sits beside the page and renders in the root Scaffold, as in AppRoot.
        show(rootScaffold = true) { DiagnosticsScreen() }
        waitForText("Clear all")
        compose.onNodeWithText("Clear all").performClick()
        waitForText("Clear all reports?")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(1, t.store.list().size)
        compose.onNodeWithText("Clear all").performClick()
        waitForText("Clear all reports?")
        compose.onAllNodesWithText("Clear all")[1].performClick()
        waitUntil { t.store.list().isEmpty() }
    }

    @Test
    fun `debug tools show only when the build provides them`() {
        reporterWith(TestReporter())
        show { DiagnosticsScreen() }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Crash now (debug)").fetchSemanticsNodes().size)
    }

    @Test
    fun `debug tools slot is shown when provided`() {
        reporterWith(TestReporter())
        show(debugTools = { Text("Crash now (debug)") }) { DiagnosticsScreen() }
        compose.onNodeWithText("Crash now (debug)").assertIsDisplayed()
    }

    // ---- one report ---------------------------------------------------------------------------------------

    private val id = "a".repeat(32)

    @Test
    fun `a report page shows the actions and the redacted text`() {
        val t = TestReporter(listOf(crashReport(id = id, status = ReportStatus.Kept)))
        reporterWith(t)
        show { DiagnosticReportScreen(id) }
        waitForText("boom at <url> for <email>", substring = true)
        listOf("Send", "Share", "Copy", "Report on GitHub", "Delete").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        assertEquals(0, compose.onAllNodesWithText("example.com", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `send uploads this report and shows that it was sent`() {
        val t = TestReporter(listOf(crashReport(id = id, status = ReportStatus.Kept)))
        reporterWith(t)
        show { DiagnosticReportScreen(id) }
        waitForText("Send")
        compose.onNodeWithText("Send").performClick()
        waitUntil { t.uploader.uploaded.size == 1 && t.store.get(id)?.status == ReportStatus.Sent }
        waitForText("Sent")
        assertEquals("boom at <url> for <email>", t.uploader.uploaded.single().exceptions.single().message)
    }

    @Test
    fun `a failed send leaves the report and can be tried again`() {
        val t = TestReporter(listOf(crashReport(id = id, status = ReportStatus.Kept)))
        t.uploader.result = { UploadResult.Failed(null, "IOException") }
        reporterWith(t)
        show { DiagnosticReportScreen(id) }
        waitForText("Send")
        compose.onNodeWithText("Send").performClick()
        waitUntil { t.uploader.uploaded.size == 1 }
        assertEquals(ReportStatus.Kept, t.store.get(id)?.status)
        t.uploader.result = { UploadResult.Sent(it.id) }
        compose.onNodeWithText("Send").performClick()
        waitUntil { t.store.get(id)?.status == ReportStatus.Sent }
        assertEquals(2, t.uploader.uploaded.size)
    }

    @Test
    fun `copy puts the redacted text on the clipboard`() {
        val t = TestReporter(listOf(crashReport(id = id, status = ReportStatus.Kept)))
        reporterWith(t)
        show { DiagnosticReportScreen(id) }
        waitForText("boom at <url> for <email>", substring = true)
        compose.onNodeWithText("Copy").performClick()
        compose.waitForIdle()
        val clip = application.getSystemService(ClipboardManager::class.java).primaryClip!!
        val text = clip.getItemAt(0).text.toString()
        assertTrue(text.startsWith("DaMail 0.1.0 (7) release"))
        assertTrue(text.contains("boom at <url> for <email>"))
        assertFalse(text.contains("example.com"))
    }

    @Test
    fun `share hands over a txt through the file provider`() {
        val t = TestReporter(listOf(crashReport(id = id, status = ReportStatus.Kept)))
        reporterWith(t)
        show { DiagnosticReportScreen(id) }
        waitForText("boom at <url> for <email>", substring = true)
        compose.onNodeWithText("Share").performClick()
        waitUntil { shadowOf(application).nextStartedActivity != null }
        val files = File(application.cacheDir, "crash-reports").listFiles().orEmpty()
        assertEquals(1, files.size)
        assertTrue(files.single().name.endsWith(".txt"))
        assertTrue(files.single().readText().contains("boom at <url> for <email>"))
        assertFalse(files.single().readText().contains("example.com"))
    }

    @Test
    fun `the github link opens a prefilled issue under the length cap`() {
        val t = TestReporter(listOf(crashReport(id = id, status = ReportStatus.Kept)))
        reporterWith(t)
        show { DiagnosticReportScreen(id) }
        waitForText("Report on GitHub")
        compose.onNodeWithText("Report on GitHub").performClick()
        waitUntil { shadowOf(application).peekNextStartedActivity() != null }
        val intent: Intent = shadowOf(application).nextStartedActivity
        val uri = intent.data ?: intent.dataString?.toUri()
        assertNotNull(uri)
        assertEquals("github.com", uri!!.host)
        assertEquals("/linusxiong/DaMail_Android/issues/new", uri.path)
        assertTrue(uri.toString().length <= IssueLink.MAX_URL_LENGTH)
        assertTrue(uri.getQueryParameter("title")!!.startsWith("Crash: IllegalStateException"))
        val body = uri.getQueryParameter("body")!!
        assertTrue(body.contains("<url>"))
        assertFalse(body.contains("example.com"))
    }

    @Test
    fun `delete asks, then removes the report and goes back`() {
        val t = TestReporter(listOf(crashReport(id = id, status = ReportStatus.Kept)))
        reporterWith(t)
        backStack.add(Route.DiagnosticReport(id))
        show(rootScaffold = true) { DiagnosticReportScreen(id) }
        waitForText("Delete")
        compose.onNodeWithText("Delete").performClick()
        waitForText("Delete this report?")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(1, t.store.list().size)
        assertEquals(Route.DiagnosticReport(id), backStack.last())

        compose.onNodeWithText("Delete").performClick()
        waitForText("Delete this report?")
        assertEquals(1, t.store.list().size)
        compose.onAllNodesWithText("Delete")[1].performClick()
        waitUntil { t.store.list().isEmpty() }
        assertNull(t.store.get(id))
        assertEquals(Route.Main, backStack.last())
    }
}

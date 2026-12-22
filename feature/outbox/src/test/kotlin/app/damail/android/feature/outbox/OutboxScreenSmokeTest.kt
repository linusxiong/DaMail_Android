package app.damail.android.feature.outbox

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.drafts.DraftRepository
import app.damail.android.core.model.Address
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.model.DraftSummary
import app.damail.android.core.network.DamailJson
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.nav.core.NavBackStack

/** Renders the list for real (Robolectric): sections, rows of every state and their buttons. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h2400dp-xxhdpi")
class OutboxScreenSmokeTest {
    @get:Rule
    val rule = createComposeRule()
    private val restoring = StateRestorationTester(rule)

    private fun draft(
        id: Long,
        status: DraftStatus,
        subject: String,
        source: String = "web",
        sendAt: String? = null,
        error: String? = null,
        note: String? = null,
    ) = DraftSummary(
        id = id,
        accountId = 1,
        accountEmail = "alice@local.test",
        to = listOf(Address(name = "Bob", address = "bob@local.test")),
        subject = subject,
        status = status,
        source = source,
        sendAt = sendAt,
        error = error,
        note = note,
        snippet = "Snippet $id",
        updatedAt = "2026-12-14T09:00:00.000Z",
    )

    @Test
    fun `every kind of row renders with its actions`() {
        val now = System.currentTimeMillis()
        val later = java.time.Instant.ofEpochMilli(now + 3_600_000).toString()
        val soon = java.time.Instant.ofEpochMilli(now + 5_000).toString()
        val sections = OutboxGroups.group(
            listOf(
                draft(1, DraftStatus.Pending, "Agent mail", source = "assistant", note = "Weekly update"),
                draft(2, DraftStatus.Queued, "Scheduled mail", sendAt = later),
                draft(3, DraftStatus.Queued, "About to go", sendAt = soon),
                draft(4, DraftStatus.Failed, "Broken mail", error = "SMTP refused"),
                draft(5, DraftStatus.Draft, "My draft"),
                draft(6, DraftStatus.Rejected, "Nope", error = "Not now"),
                draft(7, DraftStatus.Sent, "Done mail"),
            ),
            now,
        )
        val calls = mutableListOf<String>()
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                PageScaffold(title = "Outbox", onBack = null, largeTitle = false) { padding ->
                    OutboxList(
                        state = OutboxUiState(loaded = true, sections = sections),
                        padding = padding,
                        calls = RowCallbacks(
                            open = { calls += "open $it" },
                            onReject = { calls += "reject $it" },
                            onCancel = { calls += "cancel $it" },
                            onRetry = { calls += "retry $it" },
                            onDelete = { calls += "delete $it" },
                        ),
                        onDismissError = {},
                    )
                }
            }
        }
        rule.onNodeWithText("Awaiting approval").assertIsDisplayed()
        rule.onNodeWithText("Agent mail").assertIsDisplayed()
        rule.onNodeWithText("Weekly update").assertIsDisplayed()
        rule.onNodeWithText("alice@local.test · AI assistant").assertIsDisplayed()
        rule.onNodeWithText("SMTP refused").assertIsDisplayed()
        // The step a mail is waiting for is one tap away; the row itself opens the mail.
        rule.onNodeWithText("Review").performClick()
        rule.onNodeWithText("My draft").performClick()
        rule.onNodeWithText("Cancel schedule").performClick()
        rule.onNodeWithText("Undo").performClick()
        rule.onNodeWithText("Retry").performClick()
        assertEquals(listOf("open 1", "open 5", "cancel 2", "cancel 3", "retry 4"), calls)
        calls.clear()

        // Reject and delete are behind the row, uncovered by a swipe or a long press, one row at a time.
        rule.onAllNodesWithText("Delete").assertCountEquals(0)
        rule.onNodeWithText("My draft").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithText("Delete").assertIsDisplayed()
        rule.onNodeWithText("Agent mail").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onAllNodesWithText("Delete").assertCountEquals(0)
        rule.onNodeWithText("Reject").performClick()
        rule.waitForIdle()
        assertEquals(listOf("reject 1"), calls)
        rule.onAllNodesWithText("Reject").assertCountEquals(0)
        rule.onNodeWithText("Nope").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithText("Delete").performClick()
        assertEquals(listOf("reject 1", "delete 6"), calls)
    }

    private val server = Server()

    private fun showPage(vararg drafts: DraftSummary) {
        server.rows = drafts.toMutableList()
        val repo = DraftRepository(server, NoMail(), JsonCache(MemoryDao(), DamailJson), conflictRetryDelayMs = 0)
        val vm = OutboxViewModel(repo, emptyFlow())
        val navigator = Navigator(NavBackStack().also { it.add(Route.Main) })
        restoring.setContent {
            CompositionLocalProvider(LocalNavigator provides navigator) {
                DamailTheme(dynamicColor = false) { OutboxPage(vm) }
            }
        }
        await { shown(drafts.first().subject) }
    }

    private fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun await(condition: () -> Boolean) = rule.waitUntil(10_000) {
        rule.waitForIdle()
        condition()
    }

    private fun swipeAndTap(subject: String, button: String) {
        rule.onNodeWithText(subject).performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithText(button).performClick()
        rule.waitForIdle()
    }

    @Test
    fun `a draft is deleted after a yes, also when the screen was turned meanwhile`() {
        showPage(draft(5, DraftStatus.Draft, "My draft"))
        swipeAndTap("My draft", "Delete")
        rule.onNodeWithText("Delete this draft?").assertIsDisplayed()
        rule.onNodeWithText("This cannot be undone.").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Delete this draft?").assertCountEquals(0)
        assertEquals(emptyList<String>(), server.calls)

        swipeAndTap("My draft", "Delete")
        restoring.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Delete this draft?").assertIsDisplayed()
        assertEquals(emptyList<String>(), server.calls)
        rule.onNodeWithText("Delete").performClick()
        await { server.calls == listOf("delete 5") }
    }

    @Test
    fun `the question about a sent record keeps its words while it closes`() {
        showPage(draft(7, DraftStatus.Sent, "Done mail"))
        swipeAndTap("Done mail", "Delete")
        rule.onNodeWithText("Delete this sent record?").assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Cancel").performClick()
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText("Delete this sent record?").assertExists()
        rule.onAllNodesWithText("Delete this draft?").assertCountEquals(0)
    }

    @Test
    fun `a mail is rejected after a yes, with the note`() {
        showPage(draft(1, DraftStatus.Pending, "Agent mail", source = "assistant"))
        swipeAndTap("Agent mail", "Reject")
        rule.onNodeWithText("Reject this email?").assertIsDisplayed()
        assertEquals(emptyList<String>(), server.calls)
        rule.onNode(hasSetTextAction()).performTextInput("Not now")
        rule.onNodeWithText("Reject").performClick()
        await { server.calls == listOf("reject 1 Not now") }
    }

    @Test
    fun `an action that fails says so above the rows`() {
        val drafts = List(60) { draft(it + 1L, DraftStatus.Draft, "Draft $it") }
        var state by mutableStateOf(OutboxUiState(loaded = true, sections = OutboxGroups.group(drafts, 0)))
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                PageScaffold(title = "Outbox", onBack = null, largeTitle = false) { padding ->
                    OutboxList(state, padding, RowCallbacks({}, {}, {}, {}, {}), onDismissError = {})
                }
            }
        }
        val before = rule.onNodeWithText("Draft 0").getUnclippedBoundsInRoot().top
        state = state.copy(actionError = IllegalStateException("down"))
        assertTrue(rule.onNodeWithText("Draft 0").getUnclippedBoundsInRoot().top > before)
    }
}

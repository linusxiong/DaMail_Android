package app.damail.android.feature.reader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.damail.android.core.model.Address
import app.damail.android.core.model.Folder
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.Label
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.reader.FollowUpTime
import app.damail.android.feature.reader.message
import app.damail.android.feature.reader.security.LinkWarning
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import java.time.Instant
import java.time.ZoneId

/** The dialogs and sheets need a miuix popup host; check they open and show their content. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OverlaysSmokeTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent { DamailTheme { Scaffold { content() } } }

    private fun waitFor(text: String) {
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).assertExists()
    }

    @Test fun `a risky link shows the real target and the reasons`() {
        val warning =
            LinkWarning(
                href = "http://203.0.113.9/login",
                target = "https://evil.example.net/x",
                host = "203.0.113.9",
                mainDomain = "203.0.113.9",
                flags = listOf("ip", "mismatch"),
                shownHost = "www.example.com",
                dangerousMail = true,
            )
        show { RiskyLinkDialog(true, warning, onOpen = {}, onDismiss = {}) }
        waitFor("Open suspicious link?")
        waitFor("Open anyway")
        waitFor("Uses a raw IP address instead of a domain name")
        waitFor("Link text shows www.example.com, but it actually points to 203.0.113.9")
    }

    private fun reminders(remindIn: (Long) -> Unit = {}, remindAt: (Instant) -> Unit = {}, stop: () -> Unit = {}, clear: () -> Unit = {}) =
        FollowUpActions(remindIn, remindAt, stop, clear)

    @Test fun `the reminder sheet opens the wheels in place on tomorrow morning and sets that moment`() {
        val now = Instant.parse("2026-12-14T10:00:00Z")
        var picked: Instant? = null
        show { FollowUpSheet(true, message(1), now, reminders(remindAt = { picked = it }), onDismiss = {}) }
        waitFor("Remind me")
        compose.onNodeWithText("Set reminder").assertDoesNotExist()
        compose.onNodeWithText("Pick date and time…").performScrollTo().performClick()
        waitFor("Set reminder")
        compose.onNodeWithText("Set reminder").performScrollTo().assertIsEnabled().performClick()
        compose.waitForIdle()
        val zone = ZoneId.systemDefault()
        assertEquals(FollowUpTime.initial(null, now, zone).atZone(zone).toInstant(), picked)
    }

    @Test fun `the reminder sheet offers what fits the state`() {
        val now = Instant.parse("2026-12-14T10:00:00Z")
        val due = message(1).copy(followUp = FollowUpBrief(1, FollowUpStatus.Due, "2026-12-14T09:00:00Z"))
        var days = 0L
        var stopped = false
        show { FollowUpSheet(true, due, now, reminders(remindIn = { days = it }, stop = { stopped = true }), onDismiss = {}) }
        waitFor("Reminder due")
        waitFor("Cancel reminder")
        compose.onNodeWithText("Stop waiting for a reply").assertDoesNotExist()
        compose.onNodeWithText("Mark done").performScrollTo().performClick()
        assertEquals(true, stopped)
        compose.onNodeWithText("In 1 week").performScrollTo().performClick()
        assertEquals(7L, days)
    }

    @Test fun `mail the user stopped waiting for can be waited for again`() {
        val done = message(1).copy(followUp = FollowUpBrief(1, FollowUpStatus.Done))
        var cleared = false
        show { FollowUpSheet(true, done, Instant.now(), reminders(clear = { cleared = true }), onDismiss = {}) }
        waitFor("Wait for a reply again")
        compose.onNodeWithText("Tomorrow").assertDoesNotExist()
        compose.onNodeWithText("Wait for a reply again").performClick()
        assertEquals(true, cleared)
    }

    @Test fun `the remote images confirmation opens`() {
        show { RemoteImagesDialog(true, onConfirm = {}, onDismiss = {}) }
        waitFor("Load remote images?")
    }

    @Test fun `the folder sheet names the mail and greys the folder it is in`() {
        var picked: String? = null
        show {
            FolderSheet(
                show = true,
                message = message(1),
                subject = "Lunch",
                folders = listOf(Folder(1, 1, "INBOX", "INBOX", specialUse = "\\Inbox"), Folder(2, 1, "Work", "Work")),
                current = "INBOX",
                onPick = { picked = it.path },
                onDismiss = {},
            )
        }
        waitFor("Sender 1")
        waitFor("Lunch")
        compose.onNodeWithText("Inbox").assertIsNotEnabled()
        compose.onNodeWithText("Work").performClick()
        assertEquals("Work", picked)
    }

    @Test fun `the label sheet toggles labels`() {
        var toggled: Pair<Long, Boolean>? = null
        val labels = listOf(Label(1, "Bills", names = mapOf("en" to "Bills"), color = "gold"), Label(2, "Travel"))
        show {
            LabelSheet(
                show = true,
                message = message(1, labels = listOf(LabelBrief(1, "Bills"))),
                subject = "Lunch",
                labels = labels,
                onToggle = { label, add -> toggled = label.id to add },
                onDismiss = {},
            )
        }
        waitFor("Travel")
        compose.onNodeWithText("Travel").performClick()
        assertEquals(2L to true, toggled)
        compose.onNodeWithText("Bills").performClick()
        assertEquals(1L to false, toggled)
    }

    @Test fun `the address sheet offers the contact actions`() {
        show { AddressSheet(true, Address("Pat", "pat@example.com"), {}, {}, {}, {}, {}) }
        waitFor("pat@example.com")
        waitFor("Copy address")
        waitFor("Mail from them")
    }

    @Test fun `the panel closes before it acts`() {
        val calls = mutableListOf<String>()
        show {
            MessagePanel(true, message(1), PanelContext(), onDismiss = { calls += "closed" }, onAction = { calls += it.name })
        }
        waitFor("Sender 1")
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Flag").performScrollTo().performClick()
        assertEquals(listOf("closed", "Delete", "closed", "Flag"), calls)
    }
}

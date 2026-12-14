package app.damail.android.feature.reader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.model.Address
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.reader.FollowUpTime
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
        show { RiskyLinkDialog(warning, onOpen = {}, onDismiss = {}) }
        waitFor("Open suspicious link?")
        waitFor("Open anyway")
        waitFor("• Uses a raw IP address instead of a domain name")
        waitFor("• Link text shows www.example.com, but it actually points to 203.0.113.9")
    }

    @Test fun `the follow-up sheet shows tomorrow morning and sets the moment on the wheels`() {
        val now = Instant.parse("2026-12-14T10:00:00Z")
        var picked: Instant? = null
        show { FollowUpSheet(current = null, now = now, onPick = { picked = it }, onDismiss = {}) }
        waitFor("Remind me")
        compose.onNodeWithContentDescription("Set reminder").assertIsEnabled().performClick()
        compose.waitForIdle()
        val zone = ZoneId.systemDefault()
        assertEquals(FollowUpTime.initial(null, now, zone).atZone(zone).toInstant(), picked)
    }

    @Test fun `the remote images confirmation opens`() {
        show { RemoteImagesDialog(onConfirm = {}, onDismiss = {}) }
        waitFor("Load remote images?")
    }

    @Test fun `the folder sheet lists folders`() {
        show {
            FolderSheet(listOf(Folder(1, 1, "INBOX", "INBOX", specialUse = "\\Inbox"), Folder(2, 1, "Work", "Work")), onPick = {
            }, onDismiss = {})
        }
        waitFor("Inbox")
        waitFor("Work")
    }

    @Test fun `the label sheet shows loading and then labels`() {
        show {
            LabelSheet(listOf(Label(1, "Bills", names = mapOf("en" to "Bills"), color = "gold")), setOf(1L), onToggle = { _, _ ->
            }, onDismiss = {})
        }
        waitFor("Choose a label")
        waitFor("Bills")
    }

    @Test fun `the address sheet offers the contact actions`() {
        show { AddressSheet(Address("Pat", "pat@example.com"), {}, {}, {}, {}, {}) }
        waitFor("pat@example.com")
        waitFor("Copy address")
        waitFor("Mail from them")
    }
}

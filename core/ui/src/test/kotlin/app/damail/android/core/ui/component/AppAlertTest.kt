package app.damail.android.core.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text

/** An alert as the pages use it: about something that may be gone the moment it is confirmed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xxhdpi")
class AppAlertTest {
    @get:Rule val rule = createComposeRule()

    private var asked by mutableStateOf<String?>(null)
    private val deleted = mutableListOf<String?>()

    private fun show() {
        rule.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold { _ ->
                    Text("Ask", Modifier.clickable { asked = "report" })
                    val shown = rememberLast(asked)
                    AppAlert(
                        show = asked != null,
                        title = "Delete the $shown?",
                        confirmText = "Delete",
                        onConfirm = {
                            deleted += shown
                            asked = null
                        },
                        onDismissRequest = { asked = null },
                        destructive = true,
                    )
                }
            }
        }
        rule.onNodeWithText("Ask").performClick()
        rule.onNodeWithText("Delete the report?").assertExists()
        assertEquals(emptyList<String?>(), deleted)
    }

    @Test fun `it keeps its words while it closes, and a second tap does nothing`() {
        show()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Delete").performClick()
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText("Delete the report?").assertExists()
        rule.onNodeWithText("Delete").performClick()
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(listOf<String?>("report"), deleted)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithText("Delete the report?").assertDoesNotExist()
    }

    @Test fun `cancelling does nothing`() {
        show()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Delete the report?").assertDoesNotExist()
        assertEquals(emptyList<String?>(), deleted)
    }
}

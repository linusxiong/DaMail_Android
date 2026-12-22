package app.damail.android.feature.mail.component

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** A question is still on the screen for a moment after it has been answered, when what it counted is gone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xxhdpi")
class ConfirmDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var show by mutableStateOf(true)
    private var unread by mutableStateOf(12)
    private var answers = 0

    private fun open() {
        compose.setContent {
            DamailTheme {
                Scaffold {
                    ConfirmDialog(
                        show = show,
                        title = "Mark $unread as read?",
                        message = if (unread > 0) "They stay where they are." else null,
                        confirmText = if (unread > 0) "Mark as read" else "Nothing",
                        onConfirm = {
                            answers++
                            unread = 0
                        },
                        onDismiss = { show = false },
                    )
                }
            }
        }
        compose.onNodeWithText("Mark 12 as read?").assertExists()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test fun `it closes with the words it was asked with`() {
        open()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Mark as read").performClick()
        var frames = 0
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            if (!shown("Cancel")) return@repeat
            frames++
            listOf("Mark 12 as read?", "They stay where they are.", "Mark as read").forEach { assertTrue("$it, frame $frames", shown(it)) }
        }
        assertTrue("$frames frames", frames in 5..30)
        assertEquals(1, answers)
    }

    @Test fun `a second tap while it closes does nothing`() {
        open()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Mark as read").performClick()
        repeat(4) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Mark as read").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, answers)
        assertTrue("closed", !shown("Cancel"))
    }

    @Test fun `it counts along while it is open`() {
        open()
        compose.runOnUiThread { unread = 13 }
        compose.onNodeWithText("Mark 13 as read?").assertExists()
    }
}

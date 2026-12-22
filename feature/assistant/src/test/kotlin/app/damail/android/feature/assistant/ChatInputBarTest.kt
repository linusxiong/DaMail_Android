package app.damail.android.feature.assistant

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.height
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The input capsule: sending, stopping, the attached mail, and where the button sits. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h800dp-xxhdpi")
class ChatInputBarTest {
    @get:Rule val compose = createComposeRule()

    private var streaming by mutableStateOf(false)
    private var enabled by mutableStateOf(true)
    private var context by mutableStateOf<ThreadContext?>(null)
    private val sent = mutableListOf<String>()
    private var accept = true
    private var stops = 0

    private fun show() {
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                ChatInputBar(
                    streaming = streaming,
                    enabled = enabled,
                    context = context,
                    onSend = {
                        sent += it
                        accept
                    },
                    onStop = { stops++ },
                    onRemoveContext = { context = null },
                )
            }
        }
    }

    private val field get() = compose.onNode(hasSetTextAction())
    private val send get() = compose.onNodeWithContentDescription("Send")

    private fun centerOfButton() = send.getBoundsInRoot().let { (it.top + it.bottom) / 2 }

    @Test
    fun `only text can be sent, and it is gone once it was accepted`() {
        show()
        send.assertIsNotEnabled()
        field.performTextInput("  ")
        send.assertIsNotEnabled()
        field.performTextInput("Hi")
        send.assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(listOf("  Hi"), sent)
        send.assertIsNotEnabled()
        compose.onNodeWithText("Ask anything").assertExists()
    }

    @Test
    fun `a question that was not accepted stays in the field`() {
        accept = false
        show()
        field.performTextInput("Hi")
        send.performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Hi").assertExists()
    }

    @Test
    fun `while an answer is coming the button stops it`() {
        streaming = true
        show()
        compose.onNodeWithContentDescription("Stop").performClick()
        assertEquals(1, stops)
    }

    @Test
    fun `the attached mail can be removed`() {
        context = ThreadContext("t", "Invoice March")
        show()
        compose.onNodeWithText("Invoice March").assertExists()
        compose.onNodeWithContentDescription("Don't include the current email").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Invoice March").assertDoesNotExist()
    }

    @Test
    fun `the button is centred on one line and level with the last of several`() {
        show()
        field.performTextInput("Hi")
        val one = field.getBoundsInRoot()
        assertEquals(48f, one.height.value, 0.5f)
        assertEquals((one.top + one.bottom).value / 2, centerOfButton().value, 0.5f)

        field.performTextInput("\nand\nmore")
        compose.waitForIdle()
        val three = field.getBoundsInRoot()
        assertTrue("the field grew", three.height > one.height * 1.5f)
        assertEquals("as far from the bottom edge as with one line", 24f, (three.bottom - centerOfButton()).value, 0.5f)
    }

    @Test
    fun `the input comes one frame after the page, and at once when the page comes back`() {
        val restoring = StateRestorationTester(compose)
        compose.mainClock.autoAdvance = false
        restoring.setContent { DamailTheme(dynamicColor = false) { OneFrameLater { BasicTextField(rememberTextFieldState()) } } }
        field.assertDoesNotExist()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        field.performTextInput("half a question")
        restoring.emulateSavedInstanceStateRestore()
        field.assertTextEquals("half a question")
    }
}

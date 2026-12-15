package app.damail.android.core.ui.component.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class GlassActionBarTest {
    @get:Rule val compose = createComposeRule()

    private val taps = mutableListOf<String>()

    private fun show(blur: Boolean) = compose.setContent {
        DamailTheme(blur = blur) {
            Box(Modifier.size(400.dp, 200.dp), contentAlignment = Alignment.BottomCenter) {
                GlassActionBar {
                    GlassAction(DamailIcons.Reply, "Reply", { taps += "reply" })
                    GlassAction(DamailIcons.Forward, "Forward", { taps += "forward" })
                }
            }
        }
    }

    @Test
    fun `a tap on an action runs only that action (glass look)`() {
        show(blur = true)
        compose.waitForIdle()
        compose.onNodeWithText("Forward").performClick()
        compose.waitForIdle()
        assertEquals(listOf("forward"), taps)
    }

    @Test
    fun `a tap on an action runs only that action (flat, blur off)`() {
        show(blur = false)
        compose.waitForIdle()
        compose.onNodeWithText("Reply").performClick()
        compose.waitForIdle()
        assertEquals(listOf("reply"), taps)
    }

    @Test
    fun `actions are buttons with a click action for accessibility`() {
        show(blur = true)
        compose.waitForIdle()
        compose.onNodeWithText("Reply").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        compose.onNodeWithText("Forward").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("forward"), taps)
    }
}

package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import app.damail.android.core.ui.component.glass.GlassGroup
import app.damail.android.core.ui.component.glass.GlassGroupIcon
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AppTopBarTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `a glass group without content takes no space and is not placed`() {
        compose.setContent {
            DamailTheme {
                GlassGroup(Modifier.testTag("empty")) {}
            }
        }
        // Not placed: it has no bounds on screen, so no stray pill is drawn.
        val bounds = compose.onNodeWithTag("empty").getBoundsInRoot()
        assertEquals(0f, bounds.width.value, 0.01f)
        assertEquals(0f, bounds.height.value, 0.01f)
    }

    @Test
    fun `a glass group with one icon is as wide as its content`() {
        compose.setContent {
            DamailTheme {
                GlassGroup(Modifier.testTag("group")) { GlassGroupIcon(DamailIcons.Delete, "Delete", {}) }
            }
        }
        val bounds = compose.onNodeWithTag("group").getBoundsInRoot()
        assertEquals(52f, bounds.width.value, 0.5f)
        compose.onNodeWithContentDescription("Delete").assertHasClickAction()
    }

    @Test
    fun `the page ends above the floating toolbar`() {
        var bottom = 0.dp
        compose.setContent {
            DamailTheme {
                PageScaffold(
                    title = "Inbox",
                    onBack = null,
                    bottomToolbar = { GlassIconButton(DamailIcons.Edit, "Compose", {}) },
                ) { padding ->
                    bottom = padding.calculateBottomPadding()
                }
            }
        }
        compose.waitForIdle()
        val toolbar = compose.onNodeWithContentDescription("Compose").getBoundsInRoot()
        val page = compose.onRoot().getBoundsInRoot()
        assertTrue("content padding $bottom does not clear the toolbar at ${toolbar.top}", page.bottom - bottom <= toolbar.top)
    }

    @Test
    fun `the large title scrolls away with the list`() {
        compose.setContent {
            DamailTheme {
                PageScaffold(title = "Inbox", subtitle = "Updated just now", onBack = null) { padding ->
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                        items(60) { Text("Row $it", Modifier.height(48.dp).testTag("row")) }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithTag("empty").assertCountEquals(0)
        val before = compose.onNodeWithText("Updated just now").getBoundsInRoot()
        compose.onRoot().performTouchInput { swipeUp() }
        compose.waitForIdle()
        val after = compose.onNodeWithText("Updated just now").getBoundsInRoot()
        assertTrue("subtitle did not move: $before -> $after", after.height < before.height || after.top < before.top)
    }
}

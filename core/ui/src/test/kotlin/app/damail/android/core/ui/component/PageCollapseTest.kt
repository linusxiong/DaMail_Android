package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text

/** What a page does for every step of its large title scrolling away. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PageCollapseTest {
    @get:Rule val compose = createComposeRule()

    private var composed = 0
    private val tops = mutableSetOf<Dp>()

    private fun show() = compose.setContent {
        DamailTheme(blur = true) {
            PageScaffold(
                title = "Mail",
                onBack = null,
                barContent = { Box(Modifier.fillMaxWidth().height(20.dp).testTag("bar end")) },
            ) { padding ->
                SideEffect {
                    composed++
                    tops += padding.calculateTopPadding()
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    items(60) { Text("Row $it", Modifier.fillMaxWidth().height(48.dp).testTag("row $it")) }
                }
                Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(10.dp).testTag("bottom"))
                }
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    @Test
    fun `the title collapses without composing the page again, and the list stays on it`() {
        show()
        compose.waitForIdle()
        val expanded = bounds("bar end").bottom
        val bottom = bounds("bottom").bottom
        assertEquals(expanded.value, bounds("row 0").top.value, 0.5f)
        assertEquals("the page knows the height of its bar from the first composition", setOf(expanded), tops)
        val before = composed

        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(center) }
        repeat(8) { step ->
            compose.onRoot().performTouchInput { moveBy(Offset(0f, -13f)) }
            compose.mainClock.advanceTimeByFrame()
            assertEquals("frame $step", bounds("bar end").bottom.value, bounds("row 0").top.value, 0.5f)
        }
        assertTrue("the title did not move", bounds("bar end").bottom < expanded)
        assertEquals("what is aligned to the bottom stays there", bottom.value, bounds("bottom").bottom.value, 0.5f)
        assertEquals("compositions while collapsing", 0, composed - before)
        compose.onRoot().performTouchInput { up() }
    }
}

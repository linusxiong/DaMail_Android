package app.damail.android.core.ui.component.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class GlassTabBarTest {
    @get:Rule val compose = createComposeRule()

    private val labels = listOf("One", "Two", "Three", "Four")

    private fun show(blur: Boolean, selected: (Int) -> Unit, initial: Int = 0) = compose.setContent {
        DamailTheme(blur = blur) {
            var current by remember { mutableIntStateOf(initial) }
            Bar(current) {
                current = it
                selected(it)
            }
        }
    }

    @Composable
    private fun Bar(current: Int, onSelect: (Int) -> Unit) {
        Box(Modifier.size(400.dp, 200.dp), contentAlignment = Alignment.BottomCenter) {
            GlassTabBar(
                selectedIndex = current,
                onSelect = onSelect,
                tabsCount = labels.size,
                backdrop = null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                labels.forEachIndexed { i, label -> GlassTab(selected = current == i, onClick = { onSelect(i) }) { Text(label) } }
            }
        }
    }

    private fun tapThirdTab(blur: Boolean) {
        val picked = mutableListOf<Int>()
        show(blur, picked::add)
        compose.waitForIdle()
        // Tap the third quarter of the capsule: the touch is handled by the capsule, not per tab.
        compose.onRoot().performTouchInput { click(Offset(width * 0.62f, height - 40f)) }
        compose.waitForIdle()
        assertEquals(listOf(2), picked)
    }

    @Test
    fun `a tap on a tab selects it with blur on`() = tapThirdTab(blur = true)

    @Test
    fun `a tap on the selected tab is a reselect, not a selection`() {
        val picked = mutableListOf<Int>()
        val reselected = mutableListOf<Int>()
        compose.setContent {
            DamailTheme(blur = false) {
                Box(Modifier.size(400.dp, 200.dp), contentAlignment = Alignment.BottomCenter) {
                    GlassTabBar(
                        selectedIndex = 2,
                        onSelect = { picked += it },
                        tabsCount = labels.size,
                        backdrop = null,
                        modifier = Modifier.fillMaxWidth(),
                        onReselect = { reselected += it },
                    ) {
                        labels.forEachIndexed { i, label -> GlassTab(selected = i == 2, onClick = {}) { Text(label) } }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { click(Offset(width * 0.62f, height - 40f)) }
        compose.waitForIdle()
        assertEquals(emptyList<Int>(), picked)
        assertEquals(listOf(2), reselected)
    }

    @Test
    fun `a tap on a tab selects it with blur off`() = tapThirdTab(blur = false)

    @Test
    fun `semantic click selects a tab (accessibility)`() {
        val picked = mutableListOf<Int>()
        show(blur = false, selected = picked::add)
        compose.waitForIdle()
        compose.onNodeWithText("Four").performClick()
        compose.waitForIdle()
        assertEquals(listOf(3), picked)
    }

    @Test
    fun `the selected tab is exposed as selected`() {
        show(blur = true, selected = {}, initial = 1)
        compose.waitForIdle()
        compose.onNodeWithText("Two").assertIsSelected()
    }
}

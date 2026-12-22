package app.damail.android.core.ui.component.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.PageScaffold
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
class GradientBarTest {
    @get:Rule val compose = createComposeRule()

    private val all = mapOf(
        "blur mask" to GradientBarStops.BlurMask,
        "blur tint" to GradientBarStops.BlurScrim,
        "flat tint" to GradientBarStops.Flat,
    )

    @Test
    fun `every gradient is strongest at the top and fades to exactly nothing at the bottom edge`() {
        for ((name, stops) in all) {
            assertEquals("$name starts at the top", 0f, stops.first().first, 0f)
            assertEquals("$name ends at the bottom", 1f, stops.last().first, 0f)
            assertEquals("$name has no edge at the bottom", 0f, stops.last().second, 0f)
            assertTrue("$name is strongest at the top", stops.first().second == stops.maxOf { it.second })
            assertTrue("$name starts opaque enough to carry the status bar", stops.first().second >= 0.7f)
            stops.zipWithNext().forEach { (a, b) ->
                assertTrue("$name positions rise: $a $b", b.first > a.first)
                assertTrue("$name only fades: $a $b", b.second <= a.second)
            }
        }
    }

    @Test
    fun `the tint is dense behind the title row and gone at the bottom`() {
        // Without a blur to dissolve what is underneath, the title needs a nearly opaque tint to stay readable.
        fun at(stops: List<Pair<Float, Float>>, p: Float): Float {
            val (a, b) = stops.zipWithNext().first { p <= it.second.first }
            return a.second + (b.second - a.second) * (p - a.first) / (b.first - a.first)
        }
        assertTrue(at(GradientBarStops.Flat, 0.5f) >= 0.9f)
        assertTrue(at(GradientBarStops.Flat, 0.7f) >= 0.9f)
        assertTrue(at(GradientBarStops.Flat, 0.97f) <= 0.2f)
        assertTrue(at(GradientBarStops.BlurScrim, 0.5f) >= 0.5f)
        assertTrue(at(GradientBarStops.BlurMask, 0.7f) >= 0.8f)
    }

    @Test
    fun `the gradient adds no height to the bar and takes no space in the page`() {
        var density = 1f
        var size = IntSize.Zero
        compose.setContent {
            density = LocalDensity.current.density
            DamailTheme(blur = false) {
                GradientBar(null, Color.White, Modifier.onSizeChanged { size = it }) { Box(Modifier.width(200.dp).height(80.dp)) }
            }
        }
        compose.waitForIdle()
        assertEquals((200 * density).toInt(), size.width)
        assertEquals((80 * density).toInt(), size.height)
    }

    @Test
    fun `a page with the gradient bar still gives content the bar height as top padding`() {
        var top = 0
        compose.setContent {
            DamailTheme(blur = true) {
                PageScaffold(title = "Mail", onBack = null) { padding ->
                    top = with(LocalDensity.current) { padding.calculateTopPadding().roundToPx() }
                    Box(Modifier.fillMaxSize().padding(padding)) { Text("x") }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("content must start below the bar: $top", top > 0)
    }
}

package app.damail.android.core.ui.component.glass

import android.graphics.RenderNode
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.DamailTheme
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawPlainBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

/** When glass is drawn again (each time with its blur). API 32: Robolectric's native renderer cannot compile the lens shader. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [32])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassRedrawTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var view: View
    private var drawn = 0

    /** Counts how often the glass asks for what is behind it. */
    private val counting =
        object : Backdrop {
            override val isCoordinatesDependent = true

            override fun DrawScope.drawBackdrop(
                density: Density,
                coordinates: LayoutCoordinates?,
                layerBlock: (GraphicsLayerScope.() -> Unit)?,
            ) {
                drawn++
            }
        }

    /** Records like the window does. A bitmap's canvas has no render nodes: there every layer runs its draw code each time. */
    private fun frame() {
        compose.waitForIdle()
        compose.runOnIdle {
            val window = RenderNode("window").apply { setPosition(0, 0, view.width, view.height) }
            view.draw(window.beginRecording())
            window.endRecording()
        }
    }

    /** Draws once per value of [state]; how many times the glass was drawn for the steps after the first frame. */
    private fun drawsWhile(state: MutableFloatState): Int {
        frame()
        val first = drawn
        assertTrue("the glass was never drawn", first > 0)
        repeat(5) {
            compose.runOnIdle { state.floatValue += 10f }
            frame()
        }
        return drawn - first
    }

    /** A page moved by [slide] (as in a page transition) with glass moved by [move] on the page. */
    private fun show(slide: FloatState, move: FloatState) = compose.setContent {
        view = LocalView.current
        DamailTheme(blur = true) {
            val page = rememberPageBackdrop()!!
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = slide.floatValue }) {
                Box(Modifier.fillMaxSize().recordPage(page))
                val glass = rememberGlassSource(page, sample = counting)
                Box(
                    Modifier
                        .offset { IntOffset(0, move.floatValue.roundToInt()) }
                        .drawPlainBackdrop(glass, { RectangleShape }, {})
                        .then(glass.tracker)
                        .size(48.dp),
                )
            }
        }
    }

    @Test
    fun `glass that moves together with its page is not drawn again`() {
        val slide = mutableFloatStateOf(0f)
        show(slide, mutableFloatStateOf(0f))
        assertEquals(0, drawsWhile(slide))
    }

    @Test
    fun `glass that moves over its page is drawn again for every step`() {
        val move = mutableFloatStateOf(0f)
        show(mutableFloatStateOf(0f), move)
        assertEquals(5, drawsWhile(move))
    }

    /** Like [GlassSource]: being positioned again is no reason to draw. */
    private val still =
        object : Backdrop by counting {
            override val isCoordinatesDependent = false
        }

    private fun drawsWhenColorChanges(content: @Composable (Color) -> Unit): Int {
        val color = mutableStateOf(Color.Gray)
        compose.setContent {
            view = LocalView.current
            DamailTheme(blur = true) { content(color.value) }
        }
        frame()
        val first = drawn
        assertTrue("the glass was never drawn", first > 0)
        compose.runOnIdle { color.value = Color.Blue }
        frame()
        return drawn - first
    }

    // On the newer version too: there the library does not draw again just because its modifier was updated.
    @Test
    @Config(sdk = [32, 35])
    fun `glass that changes its tint is drawn again`() {
        assertEquals(1, drawsWhenColorChanges { Box(Modifier.glass(still, it).size(48.dp)) })
    }

    @Test
    @Config(sdk = [32, 35])
    fun `the band behind a bar is drawn again in a new page color`() {
        assertEquals(1, drawsWhenColorChanges { GradientBar(still, it) { Box(Modifier.size(48.dp)) } })
    }
}

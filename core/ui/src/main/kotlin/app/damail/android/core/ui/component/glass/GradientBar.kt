package app.damail.android.core.ui.component.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur

/**
 * Shape of the progressive background of a top bar, as `position to alpha` pairs from the top edge
 * of the band (0) to its bottom edge (1). Positions and alphas only ever go down the page: the
 * strongest blur and tint sit under the status bar and the title, and both reach exactly zero at
 * the bottom edge, so the bar has no visible lower edge (the look of KernelSU's progressive top bar).
 */
internal object GradientBarStops {
    /** How much of the blurred copy of the content is kept. */
    val BlurMask: List<Pair<Float, Float>> =
        listOf(0f to 1f, 0.5f to 0.98f, 0.72f to 0.85f, 0.88f to 0.4f, 0.96f to 0.12f, 1f to 0f)

    /** Page color laid over the blurred copy. */
    val BlurScrim: List<Pair<Float, Float>> =
        listOf(0f to 0.8f, 0.5f to 0.72f, 0.72f to 0.58f, 0.87f to 0.3f, 0.96f to 0.1f, 1f to 0f)

    /** Page color alone (blur off, or a page that must not be recorded): dense behind the title, then gone. */
    val Flat: List<Pair<Float, Float>> =
        listOf(0f to 0.98f, 0.72f to 0.95f, 0.86f to 0.6f, 0.95f to 0.22f, 1f to 0f)
}

private val BarBlur = 28.dp

private val RectShape: () -> Shape = { RectangleShape }
private val BarEffects: BackdropEffectScope.() -> Unit = { blur(BarBlur.toPx()) }

private fun List<Pair<Float, Float>>.vertical(color: Color): Brush =
    Brush.verticalGradient(*map { (position, alpha) -> position to color.copy(alpha = alpha) }.toTypedArray())

/**
 * A top bar over a progressive gradient: [bar] (drawn without a background of its own) sits on a band
 * exactly as tall as the bar, so the fade ends at the bar's bottom edge. (A band taller than the bar,
 * drawn past its parent's bounds, took the emulator's renderer down with a segfault; see docs/mistakes.md.)
 *
 * With [backdrop] the band is a blurred copy of the page content behind it, faded out toward the
 * bottom by an alpha mask, plus a page-colored tint on top that fades the same way. Without one
 * (blur off, API 31+ anyway, or a page that must not be recorded because it holds a WebView) it is
 * the tint alone. The blur is a cross-fade rather than a variable-radius kernel, which keeps it a
 * single pass of [com.kyant.backdrop.effects.blur] and needs no RuntimeShader, so it runs on API 31+.
 *
 * Nothing here is read in composition while the page scrolls: the band follows the bar's measured
 * height in layout, and the gradients are built once per color.
 */
@Composable
fun GradientBar(backdrop: Backdrop?, surface: Color, modifier: Modifier = Modifier, bar: @Composable () -> Unit) {
    val source = if (backdrop != null) rememberGlassSource(backdrop) else null
    val stops = if (source != null) GradientBarStops.BlurScrim else GradientBarStops.Flat
    // Read while drawing: a new modifier alone does not draw the glass again (docs/mistakes.md).
    val scrim = rememberUpdatedState(remember(stops, surface) { stops.vertical(surface) })
    val bandModifier =
        remember(source) {
            if (source != null) {
                val mask = GradientBarStops.BlurMask.vertical(Color.Black)
                Modifier
                    .drawPlainBackdrop(
                        backdrop = source,
                        shape = RectShape,
                        effects = BarEffects,
                        onDrawSurface = {
                            // The bar's layer is offscreen: DstIn fades what is drawn so far (the blurred copy).
                            drawRect(mask, blendMode = BlendMode.DstIn)
                            drawRect(scrim.value)
                        },
                    ).then(source.tracker)
            } else {
                Modifier.drawBehind { drawRect(scrim.value) }
            }
        }
    Layout(
        content = {
            Box(bandModifier)
            bar()
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val barPlaceable = measurables[1].measure(loose)
        val width = constraints.constrainWidth(barPlaceable.width)
        val height = constraints.constrainHeight(barPlaceable.height)
        val band = measurables[0].measure(Constraints.fixed(width, height))
        layout(width, height) {
            band.place(0, 0)
            barPlaceable.place(0, 0)
        }
    }
}

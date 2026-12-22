package app.damail.android.core.ui.component.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import app.damail.android.core.ui.theme.LocalBlurEnabled
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * A recording of the content it is attached to (over the page color) for glass to sample, or null
 * when blur is off. Attach it with [androidx.compose.ui.Modifier.layerBackdrop] to the content only,
 * never to the bar that draws it: a bar sampling a recording that contains itself sees its own
 * previous frame. `MainScreen` records the whole tab pager once for the floating tab bar, and every
 * page records its own content for its top bar.
 *
 * Prefer [rememberPageBackdrop]: glass on it is drawn again only when it has to be.
 */
@Composable
fun rememberGlassBackdrop(pageColor: Color = MiuixTheme.colorScheme.surface): LayerBackdrop? {
    if (!LocalBlurEnabled.current) return null
    // Remembered: a new lambda would build a new LayerBackdrop (and drop its recording) every time.
    val onDraw: ContentDrawScope.() -> Unit =
        remember(pageColor) {
            {
                drawRect(pageColor)
                drawContent()
            }
        }
    return rememberLayerBackdrop(onDraw = onDraw)
}

/** [rememberGlassBackdrop] that also knows where the recorded content is; attach it with [recordPage]. */
@Composable
fun rememberPageBackdrop(pageColor: Color = MiuixTheme.colorScheme.surface): PageBackdrop? {
    val recording = rememberGlassBackdrop(pageColor) ?: return null
    return remember(recording) { PageBackdrop(recording) }
}

class PageBackdrop internal constructor(internal val recording: LayerBackdrop) : Backdrop by recording {
    private var content: LayoutCoordinates? = null

    internal val tracker: Modifier = Modifier.onGloballyPositioned { content = it }

    /** Where [glass] is on the recorded content. */
    internal fun positionOf(glass: LayoutCoordinates): Offset {
        val content = content
        return if (content != null && content.isAttached && glass.isAttached) content.localPositionOf(glass) else Offset.Unspecified
    }
}

/**
 * Records the content this is attached to for the glass above it. The empty graphicsLayer gives the content its own
 * render node: it is drawn twice (to the screen and into the recording), and with a layer in between each of those is a
 * cheap reference instead of running the content's draw code again.
 */
fun Modifier.recordPage(backdrop: PageBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop.recording).then(backdrop.tracker).graphicsLayer { }

/**
 * What one piece of glass on [page] samples. The library draws glass again whenever it is positioned, because it only knows
 * positions on screen: on every frame of a page sliding in or out, a tab change or a collapsing title, for all the glass on both
 * pages, each time with its blur. The picture in the glass depends only on where it is on its own page, so this asks for a new one
 * only when that changes. (New content behind it needs nothing: the glass refers to the recording's render node.)
 *
 * Put [tracker] right after the `drawBackdrop` that draws it.
 */
internal class GlassSource(private val page: PageBackdrop, private val sample: Backdrop) : Backdrop {
    private var glass: LayoutCoordinates? = null
    private var position by mutableStateOf(Offset.Unspecified)

    val tracker: Modifier =
        Modifier.onGloballyPositioned {
            glass = it
            position = page.positionOf(it)
        }

    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(density: Density, coordinates: LayoutCoordinates?, layerBlock: (GraphicsLayerScope.() -> Unit)?) {
        position // Read here, so a new one draws the glass again.
        with(sample) { drawBackdrop(density, glass, layerBlock) }
    }
}

/** What one piece of glass on [page] draws with: a [GlassSource] when the page's position is known, else [sample] itself. */
@Composable
internal fun rememberGlassSource(page: Backdrop, sample: Backdrop = page): Backdrop =
    remember(page, sample) { if (page is PageBackdrop) GlassSource(page, sample) else sample }

internal val Backdrop.tracker: Modifier get() = (this as? GlassSource)?.tracker ?: Modifier

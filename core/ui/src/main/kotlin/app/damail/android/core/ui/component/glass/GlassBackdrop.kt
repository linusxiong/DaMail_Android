package app.damail.android.core.ui.component.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.LocalBlurEnabled
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Where a tab page publishes the backdrop of its content so the floating tab bar (a sibling of the
 * page, in `MainScreen`) can refract the same recording instead of recording the page a second time.
 */
@Stable
class GlassBackdropHost {
    var backdrop: LayerBackdrop? by mutableStateOf(null)
        internal set
}

/** Provided by `MainScreen` around the tab pages; null for pushed pages. */
val LocalGlassBackdropHost = staticCompositionLocalOf<GlassBackdropHost?> { null }

/**
 * A recording of the page content (over the page color) for blurred bars to sample, or null when
 * blur is off. Attach it with [androidx.compose.ui.Modifier.layerBackdrop] to the content only,
 * never to the bar that draws it. A page inside `MainScreen` also hands it to the tab bar.
 */
@Composable
internal fun rememberGlassBackdrop(): LayerBackdrop? {
    if (!LocalBlurEnabled.current) return null
    val surface = MiuixTheme.colorScheme.surface
    // Remembered: a new lambda would build a new LayerBackdrop (and drop its recording) every time.
    val onDraw: ContentDrawScope.() -> Unit =
        remember(surface) {
            {
                drawRect(surface)
                drawContent()
            }
        }
    val backdrop = rememberLayerBackdrop(onDraw = onDraw)
    val host = LocalGlassBackdropHost.current
    if (host != null) {
        DisposableEffect(host, backdrop) {
            host.backdrop = backdrop
            onDispose { if (host.backdrop === backdrop) host.backdrop = null }
        }
    }
    return backdrop
}

private val RectShape: () -> Shape = { RectangleShape }
private val TopBarEffects: BackdropEffectScope.() -> Unit = { blur(TOP_BAR_BLUR.dp.toPx()) }

private const val TOP_BAR_BLUR = 24

/** Blurs [backdrop] behind a bar. The bar draws its own (translucent) color on top of it. */
internal fun Modifier.blurredBarBackground(backdrop: Backdrop): Modifier =
    drawBackdrop(backdrop = backdrop, shape = RectShape, effects = TopBarEffects, highlight = null, shadow = null)

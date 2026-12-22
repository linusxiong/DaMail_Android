package app.damail.android.core.ui.component.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import app.damail.android.core.ui.theme.LocalBlurEnabled
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * A recording of the content it is attached to (over the page color) for glass to sample, or null
 * when blur is off. Attach it with [androidx.compose.ui.Modifier.layerBackdrop] to the content only,
 * never to the bar that draws it: a bar sampling a recording that contains itself sees its own
 * previous frame. `MainScreen` records the whole tab pager once for the floating tab bar, and every
 * page records its own content for its top bar.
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

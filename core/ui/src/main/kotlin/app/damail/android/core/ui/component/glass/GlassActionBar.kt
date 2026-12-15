package app.damail.android.core.ui.component.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.damail.android.core.ui.theme.LocalBlurEnabled
import app.damail.android.core.ui.theme.LocalDarkTheme
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRuntimeShaderSupported
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Metrics of [GlassActionBar]; a page derives the bottom space its scrolling content reserves from them. */
object GlassActionBarDefaults {
    val Height = 64.dp

    /** Between the bar and the navigation bar inset, and between the bar and the content above it. */
    val Gap = 12.dp

    /** Space the bar adds at the bottom of a page, on top of the navigation bar inset. */
    val Occupied: Dp = Height + Gap * 2
}

private val ItemHeight = 56.dp
private val ItemMinWidth = 76.dp
private val BarPadding = 4.dp

/** The press animation shared by the capsule and its actions; read in graphicsLayer / draw lambdas only. */
@Stable
class GlassActionBarScope internal constructor() {
    internal val press = Animatable(0f, 0.001f)
}

private val PressSpring = spring<Float>(1f, 1000f, 0.001f)

/**
 * A floating glass capsule of actions, in the visual language of [GlassTabBar]: the same capsule,
 * tint, specular rim and shadow, and the same press animation (the capsule swells while an action is
 * held, which lights a pill behind it).
 *
 * Unlike the tab bar it **never samples what is behind it**. Sampling means recording the page
 * content into an offscreen layer, and the pages that use this bar hold the mail WebView, which
 * crashes hwui natively when drawn into one (docs/mistakes.md, ADR 0020). So the glass look is
 * painted from a translucent tint, the rim and the shadow only. The bar draws nothing but itself:
 * place it beside the scrolling content, never around it.
 *
 * With blur off ([LocalBlurEnabled]) the capsule is flat and opaque, like the tab bar's.
 */
@Composable
fun GlassActionBar(modifier: Modifier = Modifier, content: @Composable GlassActionBarScope.() -> Unit) {
    val glass = LocalBlurEnabled.current
    val dark = LocalDarkTheme.current
    val colors = MiuixTheme.colorScheme
    val scope = remember { GlassActionBarScope() }
    val container = if (glass) colors.surfaceContainer.copy(alpha = TINT_ALPHA) else colors.surfaceContainer
    val rim = rememberRim(dark)
    val shaderRim = isRuntimeShaderSupported()
    Row(
        modifier
            .graphicsLayer {
                val scale = lerp(1f, 1f + SWELL.dp.toPx() / size.width.coerceAtLeast(1f), scope.press.value)
                scaleX = scale
                scaleY = scale
            }.drawBackdrop(
                backdrop = emptyBackdrop(),
                shape = { CircleShape },
                effects = {},
                highlight = if (glass && shaderRim) ({ Highlight.Default }) else null,
                shadow = if (glass) ({ Shadow.Default }) else null,
                onDrawSurface = { drawRect(container) },
                onDrawFront =
                if (glass && !shaderRim) {
                    {
                        // API 31-32 have no shader for the specular rim: a plain gradient hairline instead.
                        val width = 1.dp.toPx()
                        drawRoundRect(
                            brush = rim,
                            topLeft = Offset(width / 2, width / 2),
                            size = Size(size.width - width, size.height - width),
                            cornerRadius = CornerRadius(size.height / 2),
                            style = Stroke(width),
                        )
                    }
                } else {
                    null
                },
            ).height(GlassActionBarDefaults.Height)
            .padding(BarPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) { scope.content() }
    }
}

@Composable
private fun rememberRim(dark: Boolean): Brush = remember(dark) {
    val strong = Color.White.copy(alpha = if (dark) 0.34f else 0.9f)
    val faint = Color.White.copy(alpha = if (dark) 0.08f else 0.25f)
    Brush.linearGradient(listOf(strong, faint, strong))
}

/**
 * One action of a [GlassActionBar]: an icon over a label. Holding it lights a pill behind it and
 * magnifies it slightly, the way the tab bar's indicator does.
 */
@Composable
fun GlassActionBarScope.GlassAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val own = remember { Animatable(0f, 0.001f) }
    val animation = rememberCoroutineScope()
    val latest by rememberUpdatedState(onClick)
    val dark = LocalDarkTheme.current
    val pill = if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.1f)
    Column(
        modifier
            .defaultMinSize(minWidth = ItemMinWidth)
            .height(ItemHeight)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label) {
                    latest()
                    true
                }
            }.pointerInput(this) {
                detectTapGestures(
                    onPress = {
                        animation.launch { press.animateTo(1f, PressSpring) }
                        animation.launch { own.animateTo(1f, PressSpring) }
                        tryAwaitRelease()
                        animation.launch { press.animateTo(0f, PressSpring) }
                        animation.launch { own.animateTo(0f, PressSpring) }
                    },
                    onTap = { latest() },
                )
            }.drawBehind {
                val progress = own.value
                if (progress > 0f) {
                    val scale = lerp(1f, PILL_SCALE, progress)
                    val pillSize = Size(size.width * scale, size.height * scale)
                    drawRoundRect(
                        color = pill.copy(alpha = pill.alpha * progress),
                        topLeft = Offset((size.width - pillSize.width) / 2, (size.height - pillSize.height) / 2),
                        size = pillSize,
                        cornerRadius = CornerRadius(pillSize.height / 2),
                    )
                }
            }.graphicsLayer {
                val scale = lerp(1f, ICON_SCALE, own.value)
                scaleX = scale
                scaleY = scale
            },
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        )
    }
}

/** Opacity of the capsule color: the page shows through a little, as through the tab bar. */
private const val TINT_ALPHA = 0.94f

/** How many dp the capsule grows by while an action is held. */
private const val SWELL = 8

private const val PILL_SCALE = 1.1f
private const val ICON_SCALE = 1.08f

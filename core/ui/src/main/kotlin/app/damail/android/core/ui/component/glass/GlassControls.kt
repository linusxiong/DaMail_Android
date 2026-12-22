package app.damail.android.core.ui.component.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalBlurEnabled
import app.damail.android.core.ui.theme.LocalDarkTheme
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRuntimeShaderSupported
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The recording of the page content that glass on this page samples, or null where nothing may be recorded
 * (blur off, or a page with a WebView: docs/mistakes.md). `PageScaffold` provides it to its bars only, never to the
 * content: glass must not sample a recording it is part of.
 */
val LocalPageBackdrop = compositionLocalOf<Backdrop?> { null }

object GlassDefaults {
    /** Buttons in the top bar. */
    val BarButton = 44.dp

    /** Buttons and fields of the floating bottom toolbar. */
    val ToolbarButton = 48.dp
}

private val CapsuleShape: () -> Shape = { CircleShape }
private val PageShadow = Shadow(radius = 20.dp, color = Color.Black.copy(alpha = 0.10f))
private const val DISABLED_ALPHA = 0.35f

/**
 * Liquid glass behind a control: blurred, slightly refracted page content under a tint of the card color, a specular rim
 * and a soft shadow. Without a [backdrop] it is the tint, rim and shadow alone (nearly opaque). [tint] colors the
 * glass solid, for the one prominent action of a bar (send, an active filter). [shape] is for glass that can grow taller
 * than a capsule should be (a text field); pass a remembered or top-level lambda, a new one rebuilds the effects.
 */
@Composable
fun Modifier.glass(
    backdrop: Backdrop? = LocalPageBackdrop.current,
    tint: Color = Color.Unspecified,
    shape: () -> Shape = CapsuleShape,
): Modifier {
    val blur = LocalBlurEnabled.current
    val dark = LocalDarkTheme.current
    val sampled = blur && backdrop != null
    val base = MiuixTheme.colorScheme.surfaceContainer.let { if (dark) MiuixTheme.colorScheme.surfaceContainerHigh else it }
    val container = tint.takeOrElse {
        if (sampled) base.copy(alpha = if (dark) 0.55f else 0.62f) else base.copy(alpha = if (blur) 0.94f else 1f)
    }
    val rim = blur && isRuntimeShaderSupported()
    val source = rememberGlassSource(backdrop ?: emptyBackdrop())
    // The whole modifier is remembered: its elements never compare equal (the library wraps [shape] in a new object every
    // time), so building it again would build the blur and lens effects again with every recomposition of the control.
    // The color is read while drawing: a new modifier alone does not draw the glass again (docs/mistakes.md).
    val surface = rememberUpdatedState(container)
    val glass =
        remember(source, shape, sampled, rim) {
            Modifier
                .drawBackdrop(
                    backdrop = source,
                    shape = shape,
                    effects = {
                        if (sampled) {
                            vibrancy()
                            blur(6.dp.toPx())
                            lens(12.dp.toPx(), 18.dp.toPx())
                        }
                    },
                    highlight = if (rim) ({ Highlight.Default }) else null,
                    shadow = { PageShadow },
                    onDrawSurface = { drawRect(surface.value) },
                ).then(source.tracker)
        }
    return this.then(glass)
}

/**
 * Several controls sharing one glass capsule, the way iOS groups toolbar items. Draws nothing at all when [content]
 * turns out empty, so a page may pass conditional actions without leaving a stray pill.
 */
@Composable
fun GlassGroup(
    modifier: Modifier = Modifier,
    height: Dp = GlassDefaults.BarButton,
    tint: Color = Color.Unspecified,
    contentColor: Color = MiuixTheme.colorScheme.onSurface,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                // Only the inner padding left: there is no content.
                if (placeable.width <= (GroupPadding * 2).roundToPx()) {
                    layout(0, 0) {}
                } else {
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
            }.glass(tint = tint)
            .height(height)
            .padding(horizontal = GroupPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

private val GroupPadding = 2.dp

/** One round glass button. [prominent] fills it with the primary color (send, an active filter). */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = GlassDefaults.BarButton,
    enabled: Boolean = true,
    prominent: Boolean = false,
    tint: Color = Color.Unspecified,
) {
    val colors = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(source)
            .glass(tint = if (prominent) colors.primary else Color.Unspecified)
            .size(size)
            .clip(CircleShape)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp).alpha(if (enabled) 1f else DISABLED_ALPHA),
            tint = tint.takeOrElse { if (prominent) colors.onPrimary else colors.onSurface },
        )
    }
}

/** One icon inside a [GlassGroup]. */
@Composable
fun GlassGroupIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(width = 48.dp, height = 44.dp)
            .clip(CircleShape)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .pressScale(source),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp).alpha(if (enabled) 1f else DISABLED_ALPHA),
            tint = tint.takeOrElse { MiuixTheme.colorScheme.onSurface },
        )
    }
}

/** A word on a glass capsule ("Select", "Edit", "Done"). [prominent]: filled with the primary color. */
@Composable
fun GlassTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = GlassDefaults.BarButton,
    enabled: Boolean = true,
    prominent: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(source)
            .glass(tint = if (prominent) colors.primary else Color.Unspecified)
            .defaultMinSize(minWidth = 60.dp)
            .height(height)
            .clip(CircleShape)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            modifier = Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = if (prominent) colors.onPrimary else colors.onSurface,
            maxLines = 1,
        )
    }
}

/** The search capsule of a bottom toolbar: looks like a field, opens the search page. */
@Composable
fun GlassSearchButton(placeholder: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        modifier
            .pressScale(source, SEARCH_PRESS_SCALE)
            .glass()
            .height(GlassDefaults.ToolbarButton)
            .clip(CircleShape)
            .clickable(source, null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(DamailIcons.Search, contentDescription = null, modifier = Modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface)
        Text(placeholder, fontSize = 16.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Glass swells a little under the finger. A node of its own, so a press recomposes neither the control nor its glass. */
private fun Modifier.pressScale(source: InteractionSource, pressedScale: Float = PRESS_SCALE): Modifier =
    this then PressScaleElement(source, pressedScale)

private data class PressScaleElement(val source: InteractionSource, val pressedScale: Float) : ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(source, pressedScale)

    override fun update(node: PressScaleNode) = node.update(source, pressedScale)

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
    }
}

private class PressScaleNode(private var source: InteractionSource, private var pressedScale: Float) :
    Modifier.Node(),
    LayoutModifierNode {
    private var scale = Animatable(1f)
    private var presses: Job? = null

    private val layer: GraphicsLayerScope.() -> Unit = {
        scaleX = scale.value
        scaleY = scale.value
    }

    override fun onAttach() {
        scale = Animatable(1f)
        follow()
    }

    fun update(source: InteractionSource, pressedScale: Float) {
        this.pressedScale = pressedScale
        if (this.source != source) {
            this.source = source
            follow()
        }
    }

    private fun follow() {
        presses?.cancel()
        presses =
            coroutineScope.launch {
                var down = 0
                source.interactions
                    .map {
                        when (it) {
                            is PressInteraction.Press -> down++
                            is PressInteraction.Release, is PressInteraction.Cancel -> down--
                        }
                        down > 0
                    }.distinctUntilChanged()
                    .collectLatest { pressed -> scale.animateTo(if (pressed) pressedScale else 1f, PressSpring) }
            }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.placeWithLayer(0, 0, layerBlock = layer) }
    }
}

private val PressSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 700f)
private const val PRESS_SCALE = 1.1f
private const val SEARCH_PRESS_SCALE = 1.03f

package app.damail.android.feature.mail.component

import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SwipeValue { Settled, Start, End }

/** What one swipe direction shows behind the row while dragging. */
class SwipeSpec(val icon: ImageVector, val color: Color)

private const val COMMIT_FRACTION = 0.4f

/**
 * A row that slides sideways to reveal an action ([startAction] when dragged to the right,
 * [endAction] to the left) and reports [onSwiped] once it has settled at the far end. Built on
 * foundation's anchoredDraggable; the offset is read in layout and draw only, so dragging never
 * recomposes. The caller removes the row (optimistic action), which disposes this state; if the
 * action fails the row comes back fresh at rest.
 */
@Composable
internal fun SwipeableRow(
    startAction: SwipeSpec?,
    endAction: SwipeSpec?,
    enabled: Boolean,
    onSwiped: (SwipeValue) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val hasStart = enabled && startAction != null
    val hasEnd = enabled && endAction != null
    if (!hasStart && !hasEnd) {
        Box(modifier) { content() }
        return
    }
    val state = remember { AnchoredDraggableState(initialValue = SwipeValue.Settled) }
    val fling = AnchoredDraggableDefaults.flingBehavior(state = state, positionalThreshold = { distance -> distance * COMMIT_FRACTION })
    val fired = remember { BooleanArray(1) }
    val settled = state.settledValue
    if (settled != SwipeValue.Settled && !fired[0]) {
        SideEffect {
            fired[0] = true
            onSwiped(settled)
        }
    }
    val startPainter = startAction?.let { rememberVectorPainter(it.icon) }
    val endPainter = endAction?.let { rememberVectorPainter(it.icon) }
    val anchorKey = remember { floatArrayOf(-1f, 0f) }
    Box(
        modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val width = placeable.width.toFloat()
                val flags = (if (hasStart) 1f else 0f) + (if (hasEnd) 2f else 0f)
                if (anchorKey[0] != width || anchorKey[1] != flags) {
                    anchorKey[0] = width
                    anchorKey[1] = flags
                    state.updateAnchors(
                        DraggableAnchors {
                            SwipeValue.Settled at 0f
                            if (hasStart) SwipeValue.Start at width
                            if (hasEnd) SwipeValue.End at -width
                        },
                    )
                }
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .anchoredDraggable(state, Orientation.Horizontal, flingBehavior = fling)
            .drawBehind { drawReveal(state.offset, startAction, startPainter, endAction, endPainter) },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(state.offset.takeUnless { it.isNaN() }?.roundToInt() ?: 0, 0) },
        ) {
            content()
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawReveal(
    offset: Float,
    start: SwipeSpec?,
    startPainter: Painter?,
    end: SwipeSpec?,
    endPainter: Painter?,
) {
    if (offset.isNaN() || offset == 0f) return
    val toStart = offset > 0
    val spec = (if (toStart) start else end) ?: return
    val painter = (if (toStart) startPainter else endPainter) ?: return
    val shown = abs(offset).coerceAtMost(size.width)
    drawRect(spec.color, topLeft = if (toStart) Offset.Zero else Offset(size.width - shown, 0f), size = Size(shown, size.height))
    val icon = 24.dp.toPx()
    val margin = 24.dp.toPx()
    if (shown > icon + margin) {
        val left = if (toStart) margin else size.width - margin - icon
        translate(left = left, top = (size.height - icon) / 2f) {
            with(painter) { draw(Size(icon, icon), colorFilter = ColorFilter.tint(Color.White)) }
        }
    }
}

package app.damail.android.feature.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.theme.LocalPageColor
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** One round button behind a row. */
internal class SwipeAction(val icon: ImageVector, val label: String, val color: Color, val onClick: () -> Unit)

/** Which row of the list shows its buttons: at most one. Rows watch it outside composition. */
@Stable
internal class SwipeOpenRow {
    var key by mutableStateOf<Any?>(null)
}

/**
 * A row that slides aside to show round buttons at its end, as in iOS lists: the row turns into a grey card with rounded
 * end corners, the buttons grow as they are uncovered. Dragging another row, scrolling the list (the caller clears
 * [openRow]) or tapping the open row closes it. The offset is only read in layout and draw, so a drag never recomposes;
 * the buttons are composed when a row is first dragged.
 *
 * Everything the buttons do must also be reachable another way (a long press here): a swipe is invisible to TalkBack.
 */
@Composable
internal fun SwipeActionRow(
    key: Any,
    openRow: SwipeOpenRow,
    actions: List<SwipeAction>,
    divider: Boolean,
    onClick: () -> Unit,
    content: @Composable (onClick: () -> Unit) -> Unit,
) {
    val state = remember { AnchoredDraggableState(initialValue = false) }
    val fling = AnchoredDraggableDefaults.flingBehavior(state = state, positionalThreshold = { it * OPEN_FRACTION })
    val drags = remember { MutableInteractionSource() }
    val revealed by remember(state) { derivedStateOf { state.shift() != 0f } }
    LaunchedEffect(state, openRow, key) {
        launch { drags.interactions.filterIsInstance<DragInteraction.Start>().collect { openRow.key = key } }
        snapshotFlow { openRow.key != key && state.settledValue }.collect { close -> if (close) launch { state.animateTo(false) } }
    }
    val page = LocalPageColor.current
    val card = MiuixTheme.colorScheme.surfaceContainerHighest
    val line = MiuixTheme.colorScheme.dividerLine
    val width = ACTION_WIDTH * actions.size + ACTIONS_END * 2
    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val open = -width.toPx()
                if (state.anchors.positionOf(true) != open) {
                    state.updateAnchors(
                        DraggableAnchors {
                            false at 0f
                            true at open
                        },
                    )
                }
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }.anchoredDraggable(state, Orientation.Horizontal, interactionSource = drags, flingBehavior = fling),
    ) {
        if (revealed) {
            Actions(actions, shift = { state.shift() }, width = width, onDone = { openRow.key = null })
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(state.offset.takeUnless { it.isNaN() }?.roundToInt() ?: 0, 0) }
                .drawBehind {
                    val shift = state.shift() / width.toPx()
                    if (shift > 0f) {
                        // Only the end corners: the other end is off screen, so the card may stick out there.
                        val corner = GroupDefaults.Corner.toPx() * (shift * CORNER_SPEED).coerceAtMost(1f)
                        val left = if (layoutDirection == LayoutDirection.Ltr) -corner else 0f
                        drawRoundRect(
                            lerp(page, card, (shift * COLOR_SPEED).coerceAtMost(1f)),
                            topLeft = Offset(left, 0f),
                            size = Size(size.width + corner, size.height),
                            cornerRadius = CornerRadius(corner),
                        )
                    }
                    if (divider) {
                        val stroke = DIVIDER.toPx()
                        val y = size.height - stroke / 2
                        val margin = PageMargin.toPx()
                        drawLine(
                            line,
                            Offset(margin, y),
                            Offset(size.width - margin, y),
                            strokeWidth = stroke,
                            alpha = 1f - (shift * COLOR_SPEED).coerceIn(0f, 1f),
                        )
                    }
                },
        ) {
            content { if (state.settledValue) openRow.key = null else onClick() }
        }
    }
}

@Composable
private fun BoxScope.Actions(actions: List<SwipeAction>, shift: () -> Float, width: Dp, onDone: () -> Unit) {
    Row(
        Modifier.matchParentSize().padding(end = ACTIONS_END),
        horizontalArrangement = Arrangement.End,
    ) {
        actions.forEach { action ->
            Column(
                Modifier
                    .width(ACTION_WIDTH)
                    .fillMaxHeight()
                    .clickable(interactionSource = null, indication = null, role = Role.Button) {
                        onDone()
                        action.onClick()
                    }.graphicsLayer {
                        val p = (shift() / width.toPx()).coerceIn(0f, 1f)
                        alpha = p
                        scaleX = START_SCALE + (1f - START_SCALE) * p
                        scaleY = scaleX
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(ACTION_CIRCLE).background(action.color, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(action.icon, contentDescription = null, Modifier.size(22.dp), tint = Color.White)
                }
                Text(
                    action.label,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** How far the row has moved aside, in pixels; 0 at rest and before the first layout. */
private fun AnchoredDraggableState<Boolean>.shift(): Float = offset.let { if (it.isNaN()) 0f else abs(it) }

private val ACTION_WIDTH = 68.dp
private val ACTION_CIRCLE = 40.dp
private val ACTIONS_END = 8.dp
private val DIVIDER = 0.5.dp
private const val OPEN_FRACTION = 0.4f
private const val START_SCALE = 0.5f

/** The row is fully a card (color, corners) well before the buttons are fully out. */
private const val COLOR_SPEED = 3f
private const val CORNER_SPEED = 2f

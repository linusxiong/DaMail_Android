package app.damail.android.feature.outbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.LocalPageColor
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** One round button behind a row. */
internal class SwipeAction(val icon: ImageVector, val label: String, val color: Color, val onClick: () -> Unit)

private val Button = 50.dp
private val ButtonColumn = 76.dp
private val EndGap = 8.dp
private val RowCorner = 24.dp

/**
 * A row that slides to the start and uncovers round buttons, as in Mail's lists; the moved row turns into a grey card.
 * One row is open at a time: [open] comes from the list, [onOpenChange] reports what the finger did. The offset is read in
 * layout and draw only, so dragging does not recompose the row.
 */
@Composable
internal fun SwipeActions(
    actions: List<SwipeAction>,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val width = with(density) { (ButtonColumn * actions.size + EndGap).toPx() }
    val anchors = remember(width, actions.isEmpty()) {
        DraggableAnchors {
            false at 0f
            if (actions.isNotEmpty()) true at -width
        }
    }
    val state = remember { AnchoredDraggableState(initialValue = false, anchors = anchors) }
    LaunchedEffect(anchors) { state.updateAnchors(anchors) }
    val change by rememberUpdatedState(onOpenChange)
    LaunchedEffect(state) { snapshotFlow { state.targetValue }.distinctUntilChanged().collect { if (it) change(true) } }
    LaunchedEffect(state) { snapshotFlow { state.settledValue }.distinctUntilChanged().collect { if (!it) change(false) } }
    LaunchedEffect(open) { if (open != state.targetValue) state.animateTo(open) }

    val moved by remember { derivedStateOf { state.offset < -0.5f } }
    val page = LocalPageColor.current
    val card = MiuixTheme.colorScheme.surfaceContainerHigh
    Box(
        modifier
            .fillMaxWidth()
            .clipToBounds()
            .anchoredDraggable(
                state,
                Orientation.Horizontal,
                enabled = actions.isNotEmpty(),
                flingBehavior = AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold = { it * 0.4f }),
            ),
    ) {
        if (moved) {
            Row(
                Modifier.align(Alignment.CenterEnd).padding(end = EndGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions.forEach { action ->
                    RoundButton(
                        action,
                        Modifier.graphicsLayer {
                            val shown = (-state.offset / width).coerceIn(0f, 1f)
                            scaleX = 0.5f + 0.5f * shown
                            scaleY = scaleX
                            alpha = shown
                        },
                    ) {
                        change(false)
                        action.onClick()
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(state.offset.takeUnless { it.isNaN() }?.roundToInt() ?: 0, 0) }
                .drawBehind {
                    val shown = (-state.offset / width).takeUnless { it.isNaN() }?.coerceIn(0f, 1f) ?: 0f
                    if (shown > 0f) {
                        // Only the end is rounded: the start of the card is past the edge of the screen.
                        val radius = RowCorner.toPx() * shown
                        drawRoundRect(
                            lerp(page, card, shown),
                            topLeft = Offset(-radius, 0f),
                            size = Size(size.width + radius, size.height),
                            cornerRadius = CornerRadius(radius),
                        )
                    }
                },
        ) {
            content()
        }
    }
}

@Composable
private fun RoundButton(action: SwipeAction, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.width(ButtonColumn).clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(Button).clip(CircleShape).background(action.color), contentAlignment = Alignment.Center) {
            Icon(action.icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = Color.White)
        }
        Text(
            action.label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

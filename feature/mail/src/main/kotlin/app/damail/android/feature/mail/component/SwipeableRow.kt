package app.damail.android.feature.mail.component

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** Part of the row's width after which letting go runs the outermost action instead of stopping at the buttons. */
private const val COMMIT_FRACTION = 0.6f

/** Speed that decides between open and closed whatever the distance. */
private val FlingVelocity = 400.dp

/** How fast the finger's excess counts where there is nothing further to pull out. */
private const val RUBBER_BAND = 0.25f

private val Button = 50.dp
private val ButtonGap = 10.dp

/** Between the row's edge and the first button. */
private val Lead = 12.dp

/** Between the last button and the edge of the screen. */
private val Trail = 14.dp
private val LabelGap = 4.dp

/**
 * A round button behind a row. [removes]: the row slides out before the action runs. [asks]: the action begins with a
 * question, so the row goes back to its place first; one that is halfway out would look as if it was gone already.
 */
internal class SwipeButton(
    val icon: ImageVector,
    val label: String,
    val color: Color,
    val removes: Boolean = false,
    val asks: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * What can be pulled out from behind the rows of a list. The buttons themselves ([startButton], [endButtons]) are only
 * built once a row moves; what the gesture has to know before that is counted here.
 */
internal class SwipeSpec(
    val hasStart: Boolean,
    val endCount: Int,
    /** Pulling all the way to the left runs the last button. */
    val endCommits: Boolean,
)

/** The rows of one list: at most one of them is open. */
@Stable
internal class SwipeGroup(private val scope: CoroutineScope, private val density: Density, private val haptics: HapticFeedback) {
    private var open: RowSwipe? = null

    fun row() = RowSwipe(this, scope, density, haptics)

    fun take(row: RowSwipe) {
        if (open !== row) open?.close()
        open = row
    }

    fun release(row: RowSwipe) {
        if (open === row) open = null
    }

    /** Closes the open row. True when there was one: the tap that did it should do nothing else. */
    fun close(): Boolean {
        val row = open ?: return false
        open = null
        row.close()
        return true
    }
}

@Composable
internal fun rememberSwipeGroup(): SwipeGroup {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    return remember(scope, density, haptics) { SwipeGroup(scope, density, haptics) }
}

/**
 * Position of one row. [offset] is read in layout and draw only, so dragging never recomposes the row; [side] and
 * [armed] change a few times per gesture and drive the composition of the buttons.
 */
@Stable
internal class RowSwipe(
    private val group: SwipeGroup,
    private val scope: CoroutineScope,
    private val density: Density,
    private val haptics: HapticFeedback,
) : RememberObserver {
    /** Pixels the row has moved: positive to the right (start button), negative to the left (end buttons). */
    var offset by mutableFloatStateOf(0f)
        private set

    /** Which buttons are visible: 1 start, -1 end, 0 none. */
    var side by mutableIntStateOf(0)
        private set

    /** Far enough that letting go runs the outermost action. */
    var armed by mutableStateOf(false)
        private set

    var width = 0f
    var spec: SwipeSpec? = null

    /** Runs the outermost action of [side]; set by the composed buttons. */
    var commit: SwipeButton? = null

    private var job: Job? = null
    val drag = DraggableState { delta -> dragBy(delta) }

    private fun openWidth(side: Int): Float = with(density) {
        val n = if (side > 0) 1 else spec?.endCount ?: 0
        (Lead + Trail + Button * n + ButtonGap * (n - 1)).toPx()
    }

    private fun canCommit(side: Int) = side > 0 || spec?.endCommits == true

    fun start() {
        job?.cancel()
        group.take(this)
    }

    private fun dragBy(delta: Float) {
        val spec = spec ?: return
        var next = offset + delta
        val towards = if (next > 0) 1 else -1
        if ((towards > 0 && !spec.hasStart) || (towards < 0 && spec.endCount == 0)) next = 0f
        val open = openWidth(towards)
        // Nothing to run at the far end: the row resists instead of following the finger out of the screen.
        if (!canCommit(towards) && abs(next) > open && abs(next) > abs(offset)) next = offset + delta * RUBBER_BAND
        move(next.coerceIn(-width, width))
        val far = canCommit(towards) && abs(offset) > width * COMMIT_FRACTION
        if (far != armed) {
            armed = far
            if (far) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    }

    private fun move(value: Float) {
        offset = value
        side = if (value > 0f) {
            1
        } else if (value < 0f) {
            -1
        } else {
            0
        }
    }

    fun stop(velocity: Float) {
        val side = side
        if (side == 0) {
            group.release(this)
            return
        }
        if (armed) {
            run(commit ?: return close(), velocity)
            return
        }
        val fling = with(density) { FlingVelocity.toPx() }
        val outward = velocity * side
        val open = if (abs(velocity) > fling) outward > 0 else abs(offset) > openWidth(side) / 2
        if (open) animateTo(openWidth(side) * side, velocity) else close(velocity)
    }

    /** Does what a tapped button or a full swipe (let go at [velocity]) stands for; a row that is about to go slides out first. */
    fun run(button: SwipeButton, velocity: Float = 0f) {
        if (button.asks) {
            close(velocity, then = button.onClick)
            return
        }
        group.release(this)
        if (!button.removes) {
            button.onClick()
            close()
            return
        }
        val side = if (side == 0) -1 else side
        job?.cancel()
        job =
            scope.launch {
                // On with the speed of the finger, and done once nothing of the row is left to see: a spring creeps through
                // its last pixels for longer than it took to get there, and only then would the gap close.
                slide(width * side, (velocity * side).coerceAtLeast(0f) * side, threshold = width * NEAR_FRACTION)
                button.onClick()
                // Normally the row is gone by now. If the list kept it, bring it back.
                delay(COME_BACK_MILLIS)
                slide(0f, 0f)
                armed = false
            }
    }

    /** Slides the row back. [then] runs when it is as good as there, unless it is taken hold of again on the way. */
    fun close(velocity: Float = 0f, then: (() -> Unit)? = null) {
        group.release(this)
        armed = false
        if (offset != 0f) animateTo(0f, velocity, then) else then?.invoke()
    }

    private fun animateTo(target: Float, velocity: Float, then: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch { slide(target, velocity, then = then) }
    }

    private suspend fun slide(target: Float, velocity: Float, threshold: Float = 0.5f, then: (() -> Unit)? = null) {
        val from = side
        var waiting = then
        animate(offset, target, velocity, spring(dampingRatio = 0.9f, stiffness = 420f, visibilityThreshold = threshold)) { value, _ ->
            // A spring may overshoot; the buttons of the other side must not flash up when a row closes.
            move(if (target == 0f && value * from < 0) 0f else value.coerceIn(-width, width))
            // The last pixels take the spring as long as the way there.
            if (abs(offset - target) <= width * NEAR_FRACTION) waiting?.also { waiting = null }?.invoke()
        }
    }

    override fun onRemembered() = Unit

    override fun onForgotten() {
        job?.cancel()
        group.release(this)
    }

    override fun onAbandoned() = Unit

    private companion object {
        const val COME_BACK_MILLIS = 600L

        /** Part of the width from where it is going at which a sliding row counts as there. */
        const val NEAR_FRACTION = 0.01f
    }
}

/**
 * A row that slides sideways over round buttons (ADR 0028). Pulled a little it stops at the buttons, pulled past
 * [COMMIT_FRACTION] of its width it runs the outermost one when let go, with one tick of haptic feedback at that point.
 * [startButton] and [endButtons] are only composed while something is visible.
 */
@Composable
internal fun SwipeableRow(
    swipe: RowSwipe,
    spec: SwipeSpec,
    enabled: Boolean,
    startButton: @Composable () -> SwipeButton,
    endButtons: @Composable () -> List<SwipeButton>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    swipe.spec = spec
    Box(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                swipe.width = placeable.width.toFloat()
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }.draggable(
                state = swipe.drag,
                orientation = Orientation.Horizontal,
                enabled = enabled,
                onDragStarted = { swipe.start() },
                onDragStopped = { velocity -> swipe.stop(velocity) },
            ),
    ) {
        val side = swipe.side
        if (side != 0) {
            val buttons = if (side > 0) listOf(startButton()) else endButtons()
            swipe.commit = buttons.last()
            SwipeButtons(swipe, buttons, atEnd = side < 0, modifier = Modifier.matchParentSize())
        }
        Box(Modifier.offset { IntOffset(swipe.offset.roundToInt(), 0) }) { content() }
    }
}

/**
 * The buttons in the space the row has left free. Up to their full number they appear one after another, growing as they
 * are uncovered; beyond that the outermost one stretches with the finger, and once letting go would run it, it takes the
 * whole space.
 */
@Composable
private fun SwipeButtons(swipe: RowSwipe, buttons: List<SwipeButton>, atEnd: Boolean, modifier: Modifier = Modifier) {
    val armed = animateFloatAsState(if (swipe.armed) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 600f), label = "armed")
    // From the edge of the screen inwards: the outermost button is drawn last, over the ones it pushes away.
    Layout(
        content = {
            buttons.forEachIndexed { index, button ->
                val last = index == buttons.lastIndex
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(button.color)
                        // One entry per button for screen readers: its label below. In front of clickable, or it clears nothing.
                        .clearAndSetSemantics { }
                        .clickable(role = Role.Button) { swipe.run(button) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        button.icon,
                        contentDescription = null,
                        modifier =
                        Modifier.size(26.dp).graphicsLayer {
                            val scale = if (last) 1f + 0.15f * armed.value else 1f
                            scaleX = scale
                            scaleY = scale
                        },
                        tint = Color.White,
                    )
                }
                Text(
                    button.label,
                    modifier = Modifier.clickable(null, indication = null, role = Role.Button) { swipe.run(button) },
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val size = Button.roundToPx()
        val gap = ButtonGap.roundToPx()
        val lead = Lead.roundToPx()
        val trail = Trail.roundToPx()
        val shown = abs(swipe.offset).roundToInt()
        val n = buttons.size
        val extra = (shown - (lead + trail + n * size + (n - 1) * gap)).coerceAtLeast(0)
        val arm = armed.value
        // Everything is worked out as distances from the edge of the screen, and mirrored for the start side.
        val places =
            List(n) { index ->
                val fromEdge = trail + (n - 1 - index) * (size + gap)
                if (index == n - 1) {
                    val full = (shown - lead - trail).coerceAtLeast(size)
                    ButtonPlace(fromEdge, lerp((size + extra).toFloat(), full.toFloat(), arm).roundToInt(), 1f)
                } else {
                    ButtonPlace(fromEdge + extra, size, 1f - arm)
                }
            }
        val pills = List(n) { measurables[it * 2].measure(Constraints.fixed(places[it].width, size)) }
        val labels = List(n) { measurables[it * 2 + 1].measure(Constraints()) }
        layout(width, height) {
            val blockHeight = size + LabelGap.roundToPx() + labels.maxOf { it.height }
            val top = (height - blockHeight) / 2
            places.forEachIndexed { index, place ->
                val uncovered = ((shown - lead / 2 - place.fromEdge).toFloat() / place.width).coerceIn(0f, 1f)
                val x = if (atEnd) width - place.fromEdge - place.width else place.fromEdge
                pills[index].placeWithLayer(x, top) {
                    val scale = lerp(0.5f, 1f, uncovered)
                    scaleX = scale
                    scaleY = scale
                    alpha = uncovered * place.alpha
                }
                val label = labels[index]
                label.placeWithLayer(x + (place.width - label.width) / 2, top + size + LabelGap.roundToPx()) {
                    alpha = uncovered * place.alpha
                }
            }
        }
    }
}

private class ButtonPlace(val fromEdge: Int, val width: Int, val alpha: Float)

package app.damail.android.feature.mail.tabs

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.groupColor
import app.damail.android.core.ui.theme.LocalDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** A row dragged closer than this to the top or bottom of the window scrolls the page; the title bar is in the way at the top. */
private val TopEdge = 120.dp
private val BottomEdge = 72.dp

/** The page scrolls this many times per second by as much as the row sticks out over the edge. */
private const val EDGE_SPEED = 8f

private val LiftedShadow = 10.dp
private val SettleSpring = spring<Float>(dampingRatio = 1f, stiffness = 500f)
private val LiftSpring = spring<Float>(dampingRatio = 1f, stiffness = 900f)

/**
 * The order of the few rows of a card while the user drags one of them. The dragged row is where the finger is; the others
 * glide to the place they get. Every position is "place in the list plus [Row.shift]" and read while laying out only, so
 * nothing is composed during a drag, and a row can be caught again while it still settles.
 */
@Stable
internal class ReorderState(
    private val scope: CoroutineScope,
    private val haptics: HapticFeedback,
    private val density: Density,
    private val scroll: ScrollState,
) {
    private class Row {
        var height = 0

        /** Distance to its place in the list: under the finger, or on the way to a new place. */
        var shift by mutableFloatStateOf(0f)

        /** 1 while it is held: above the others, with a shadow. */
        var lift by mutableFloatStateOf(0f)
        var speed = 0f
        var moving: Job? = null
        var lifting: Job? = null
    }

    private val rows = HashMap<String, Row>()
    private var ids: List<String> = emptyList()

    /** The order the user made, until the list that is passed in has it as well. */
    private var made by mutableStateOf<List<String>?>(null)
    private var held: String? = null

    /** Top of the held row if nothing limited it: follows the finger one to one. */
    private var top = 0f
    private var scrolling: Job? = null

    /** Where the rows are on the screen; for scrolling at its edges. */
    var placed: LayoutCoordinates? = null
    var onReorder: (List<String>) -> Unit = {}

    val order: List<String> get() = made?.takeIf { it.size == ids.size && it.containsAll(ids) } ?: ids

    private fun row(id: String) = rows.getOrPut(id) { Row() }

    private fun slot(order: List<String>, id: String): Int = order.takeWhile { it != id }.sumOf { row(it).height }

    fun measured(ids: List<String>, heights: List<Int>) {
        this.ids = ids
        ids.forEachIndexed { i, id -> row(id).height = heights[i] }
        rows.keys.retainAll(ids.toSet())
    }

    /** The list that is passed in changed: it caught up with [made], or it was changed elsewhere. */
    fun follow(ids: List<String>) {
        if (held == null && made.let { it == ids || it?.toSet() != ids.toSet() }) made = null
    }

    fun y(id: String): Int = (slot(order, id) + row(id).shift).roundToInt()

    fun lift(id: String): Float = row(id).lift

    fun start(id: String): Boolean {
        if (held != null || id !in ids) return false
        val row = row(id)
        row.moving?.cancel()
        held = id
        top = slot(order, id) + row.shift
        lift(row, 1f)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    fun drag(dy: Float) {
        top += dy
        moveHeld()
    }

    fun drop() {
        val row = row(held ?: return)
        held = null
        scrolling?.cancel()
        lift(row, 0f)
        row.speed = 0f
        settle(row)
        val order = order
        if (order == ids) {
            made = null
        } else {
            haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
            onReorder(order)
        }
    }

    /** One place up (-1) or down (1), for screen readers. */
    fun step(id: String, by: Int) {
        val order = order
        val from = order.indexOf(id)
        if (held != null || from < 0 || from + by !in order.indices) return
        reorder(order.toMutableList().apply { add(from + by, removeAt(from)) })
        onReorder(this.order)
    }

    private fun moveHeld() {
        val id = held ?: return
        val order = order
        if (id !in order) return
        val row = row(id)
        val y = top.coerceIn(0f, (order.sumOf { row(it).height } - row.height).toFloat())
        val new = order.toMutableList()
        while (true) {
            val i = new.indexOf(id)
            val slot = slot(new, id)
            val above = new.getOrNull(i - 1)
            val below = new.getOrNull(i + 1)
            // Halfway over a neighbor they swap; the same line counts on the way back.
            if (below != null && y > slot + row(below).height / 2f) {
                new.add(i + 1, new.removeAt(i))
            } else if (above != null && y < slot - row(above).height / 2f) {
                new.add(i - 1, new.removeAt(i))
            } else {
                break
            }
        }
        if (new != order) {
            reorder(new)
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        row.shift = y - slot(new, id)
        scrollAtEdge(y, row.height)
    }

    /** Every row but the held one stays where it is on the screen and glides to its new place from there. */
    private fun reorder(new: List<String>) {
        val old = order
        new.forEach { id ->
            val distance = slot(old, id) - slot(new, id)
            if (id != held && distance != 0) {
                val row = row(id)
                row.shift += distance
                settle(row)
            }
        }
        made = new
    }

    private fun settle(row: Row) {
        row.moving?.cancel()
        row.moving =
            scope.launch {
                animate(row.shift, 0f, row.speed, SettleSpring) { value, speed ->
                    row.shift = value
                    row.speed = speed
                }
            }
    }

    private fun lift(row: Row, to: Float) {
        row.lifting?.cancel()
        row.lifting = scope.launch { animate(row.lift, to, animationSpec = LiftSpring) { value, _ -> row.lift = value.coerceIn(0f, 1f) } }
    }

    /** How far the held row is over the edge of the window, 0 inside it. */
    private fun overEdge(y: Float, height: Int): Float {
        val list = placed?.takeIf { it.isAttached } ?: return 0f
        val top = list.positionInRoot().y + y
        val bottom = list.findRootCoordinates().size.height - top - height
        return with(density) {
            when {
                top < TopEdge.toPx() -> top - TopEdge.toPx()
                bottom < BottomEdge.toPx() -> BottomEdge.toPx() - bottom
                else -> 0f
            }
        }
    }

    private fun scrollAtEdge(y: Float, height: Int) {
        if (scrolling?.isActive == true || overEdge(y, height) == 0f) return
        scrolling =
            scope.launch {
                var last = withFrameNanos { it }
                while (true) {
                    val now = withFrameNanos { it }
                    val id = held ?: break
                    val row = row(id)
                    val wanted = overEdge(slot(order, id) + row.shift, row.height) * EDGE_SPEED * (now - last) / 1e9f
                    // The list moves under a finger that does not.
                    val moved = scroll.dispatchRawDelta(wanted)
                    if (moved == 0f) break
                    drag(moved)
                    last = now
                }
            }
    }
}

@Composable
internal fun rememberReorderState(scroll: ScrollState, onReorder: (List<String>) -> Unit): ReorderState {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val latest by rememberUpdatedState(onReorder)
    return remember(scope, haptics, density, scroll) {
        ReorderState(scope, haptics, density, scroll).also { state -> state.onReorder = { latest(it) } }
    }
}

/**
 * Rows of a card that can be put into another order. [row] adds [reorderHandle] to its handle and [reorderOnLongPress] to
 * itself; `ReorderState.onReorder` is called once, when the row is let go.
 */
@Composable
internal fun ReorderColumn(state: ReorderState, ids: List<String>, modifier: Modifier = Modifier, row: @Composable (String) -> Unit) {
    val card = groupColor()
    // A shadow is not seen on black: there the row gets lighter.
    val lifted = if (LocalDarkTheme.current) MiuixTheme.colorScheme.surfaceContainerHigh else card
    LaunchedEffect(state, ids) { state.follow(ids) }
    Layout(
        content = {
            ids.forEach { id -> key(id) { Box(Modifier.drawBehind { drawRect(lerp(card, lifted, state.lift(id))) }) { row(id) } } }
        },
        modifier = modifier.onPlaced { state.placed = it },
    ) { measurables, constraints ->
        val rows = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        state.measured(ids, rows.map { it.height })
        layout(constraints.maxWidth, rows.sumOf { it.height }) {
            ids.forEachIndexed { i, id ->
                rows[i].placeWithLayer(0, state.y(id), zIndex = if (state.lift(id) > 0f) 1f else 0f) {
                    shadowElevation = LiftedShadow.toPx() * state.lift(id)
                }
            }
        }
    }
}

/** On the handle of a row: it moves with the finger from the first touch on. */
internal fun Modifier.reorderHandle(state: ReorderState, id: String): Modifier = pointerInput(state, id) {
    awaitEachGesture {
        val down = awaitFirstDown()
        // Neither a tap of the row nor the start of a scroll.
        down.consume()
        dragRow(state, id, down.id)
    }
}

/** On the row itself, inside its `clickable`: letting go after a long press is not a tap. */
internal fun Modifier.reorderOnLongPress(state: ReorderState, id: String): Modifier = pointerInput(state, id) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        dragRow(state, id, held.id)
    }
}

private suspend fun AwaitPointerEventScope.dragRow(state: ReorderState, id: String, pointer: PointerId) {
    if (!state.start(id)) return
    try {
        drag(pointer) {
            state.drag(it.positionChange().y)
            it.consume()
        }
        currentEvent.changes.forEach { if (it.changedToUp()) it.consume() }
    } finally {
        // Also when the gesture is taken away (a system gesture, the row leaving the page).
        state.drop()
    }
}

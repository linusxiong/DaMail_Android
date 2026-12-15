package app.damail.android.feature.mail.component

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.damail.android.feature.mail.R
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.nav.gesture.PredictiveBackHandler
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils

private val MaxPanelWidth = 360.dp
private const val PANEL_WIDTH_FRACTION = 0.8f
private val PanelCorner = 24.dp

/** A fling faster than this (dp per second) closes or opens the drawer whatever its position. */
private val FlingVelocity = 700.dp

private val OpenSpec = folmeSpring<Float>(damping = 0.95f, response = 0.36f, visibilityThreshold = 0.001f)
private val CloseSpec = folmeSpring<Float>(damping = 1f, response = 0.3f, visibilityThreshold = 0.001f)

/** The panel color: miuix's card color (white on the light gray page, dark gray on the black one), so it stands out in both themes. */
@Composable
internal fun drawerContainerColor() = MiuixTheme.colorScheme.surfaceContainer

/**
 * A modal navigation drawer: a panel sliding in from the start edge over the whole screen, with a
 * dimmed scrim behind it. Closes on a scrim tap, the system back gesture (predictive: the panel follows
 * the finger), or a drag towards the edge; [onDismissRequest] is told, and the caller flips [show].
 *
 * Like `OverlayBottomSheet` it hands its content to miuix's root popup host (`MiuixPopupUtils.DialogLayout`,
 * `renderInRootScaffold` on), so it covers the top bar, the floating tab bar and the buttons of any page,
 * and it depends on nothing of the page it is declared in. miuix has no drawer; the animation and the
 * gesture handling are ours, kept out of composition: the panel offset and the scrim alpha are read in the
 * draw phase only.
 *
 * The panel is 80% of the window wide, at most 360 dp. It is laid out edge to edge: [content] gets the full
 * panel, behind the system bars, and pads itself with the insets.
 */
@Composable
internal fun NavDrawer(show: Boolean, onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    // 0 = closed, 1 = open. The host stays composed (mounted) until the closing animation has finished.
    val open = remember { Animatable(0f, visibilityThreshold = 0.001f) }
    val mounted = remember { mutableStateOf(false) }
    val latestDismiss by rememberUpdatedState(onDismissRequest)

    LaunchedEffect(show) {
        if (show) {
            mounted.value = true
            open.animateTo(1f, OpenSpec)
        } else if (mounted.value) {
            open.animateTo(0f, CloseSpec)
            mounted.value = false
        }
    }

    MiuixPopupUtils.DialogLayout(
        visible = mounted,
        enterTransition = EnterTransition.None,
        exitTransition = ExitTransition.None,
        enableWindowDim = false,
        enableAutoLargeScreen = false,
    ) {
        DrawerHost(open = open, show = show, onDismiss = { latestDismiss() }, content = content)
    }
}

@Composable
private fun DrawerHost(open: Animatable<Float, AnimationVector1D>, show: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val panelWidth: Dp = minOf(windowWidth * PANEL_WIDTH_FRACTION, MaxPanelWidth)
    val panelWidthPx = with(density) { panelWidth.toPx() }
    val flingPx = with(density) { FlingVelocity.toPx() }
    val scope = rememberCoroutineScope()
    val dim = MiuixTheme.colorScheme.windowDimming
    val surface = drawerContainerColor()
    val closeLabel = stringResource(R.string.mail_drawer_close)
    val shape = remember { RoundedCornerShape(topEnd = PanelCorner, bottomEnd = PanelCorner) }

    // While a finger is on the panel, the finger owns the position; afterwards the animation takes over from it.
    var dragging by remember { mutableStateOf(false) }
    val dragged = remember { mutableFloatStateOf(1f) }
    val progress: () -> Float = { (if (dragging) dragged.floatValue else open.value).coerceIn(0f, 1f) }

    // The handler lives in the host content, so it is registered after (= wins over) the page's navigation handler.
    PredictiveBackHandler(
        enabled = show,
        onProgress = { events -> events.collect { open.snapTo(1f - it.progress) } },
        onCommit = onDismiss,
        onCancel = { scope.launch { open.animateTo(1f, OpenSpec) } },
    )

    Box(
        Modifier
            .fillMaxSize()
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = show,
                state = rememberDraggableState { delta ->
                    val towardsOpen = if (rtl) -delta else delta
                    dragged.floatValue = (dragged.floatValue + towardsOpen / panelWidthPx).coerceIn(0f, 1f)
                },
                onDragStarted = {
                    open.stop()
                    dragged.floatValue = open.value.coerceIn(0f, 1f)
                    dragging = true
                },
                onDragStopped = { velocity ->
                    val v = if (rtl) -velocity else velocity
                    open.snapTo(dragged.floatValue)
                    dragging = false
                    if (v < -flingPx || (v < flingPx && open.value < 0.5f)) {
                        onDismiss()
                    } else {
                        open.animateTo(1f, OpenSpec, initialVelocity = v / panelWidthPx)
                    }
                },
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(dim.copy(alpha = dim.alpha * progress())) }
                .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) }
                .semantics {
                    onClick(label = closeLabel) {
                        onDismiss()
                        true
                    }
                },
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(panelWidth)
                .graphicsLayer { translationX = (progress() - 1f) * size.width * (if (rtl) -1f else 1f) }
                .clip(shape)
                .background(surface)
                // Taps on the panel itself must not reach the scrim.
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            content()
        }
    }
}

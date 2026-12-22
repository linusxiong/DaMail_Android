/*
 * Adapted from Kyant0/AndroidLiquidGlass (catalog app, components/LiquidBottomTabs.kt and
 * LiquidBottomTab.kt), with the tap handling and flat fallback of KernelSU's FloatingBottomBar.
 * Copyright 2025 Kyant, licensed under the Apache License, Version 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0).
 * Changes: miuix colors and content color instead of a hard-coded palette, drag state kept in
 * draw/layout lambdas, tab selection reported through a callback, tabs hit by position, RTL kept,
 * and a flat fallback (no backdrop) when blur is off.
 */
package app.damail.android.core.ui.component.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import app.damail.android.core.ui.theme.LocalBlurEnabled
import app.damail.android.core.ui.theme.LocalDarkTheme
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** Metrics of [GlassTabBar]; `MainScreen` derives the bottom space the tab pages reserve from them. */
object GlassTabBarDefaults {
    val Height = 64.dp

    /** Between the bar and the navigation bar inset. */
    val BottomGap = 8.dp
    val SideMargin = 20.dp
    val MaxWidth = 480.dp

    /** Space the bar occupies above the bottom edge of the window. */
    fun occupied(navigationBarInset: Dp): Dp = Height + BottomGap + navigationBarInset
}

private val IndicatorHeight = 56.dp
private val BarPadding = 4.dp

/** Finger travel below which a press on the selected tab counts as a tap (a re-tap: scroll to top). */
private val TapSlop = 8.dp

private val RubberBand = 4.dp

/** Scale of the tab contents while the indicator is pressed; read in a graphicsLayer. */
private val LocalGlassTabScale = staticCompositionLocalOf { { 1f } }

/**
 * Floating capsule tab bar (iOS 26 style): the capsule refracts and blurs the page behind it, and a
 * draggable indicator magnifies the selected tab while pressed. Tap or drag to select.
 *
 * [backdrop] is the recording of the page behind the bar (null until the page has published it).
 * With blur off ([LocalBlurEnabled]) the capsule is flat and opaque. On API 31-32 there is no
 * RuntimeShader, so the library skips the lens and the capsule is blur plus tint only.
 *
 * [content] declares the tabs with [GlassTab]; it is composed twice (normal and accent colored, the
 * latter shown through the indicator), so it must not hold state.
 */
@Composable
fun GlassTabBar(
    selectedIndex: Int,
    onSelect: (index: Int) -> Unit,
    tabsCount: Int,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    onReselect: (index: Int) -> Unit = {},
    content: @Composable RowScope.() -> Unit,
) {
    val glass = LocalBlurEnabled.current
    val surfaceBackdrop = backdrop ?: emptyBackdrop()
    val dark = LocalDarkTheme.current
    val colors = MiuixTheme.colorScheme
    val accentColor = colors.primary
    val tabColor = colors.onSurface
    // Read while drawing: a new modifier alone does not draw the glass again (docs/mistakes.md).
    val containerColor by rememberUpdatedState(if (glass) colors.surfaceContainer.copy(alpha = 0.4f) else colors.surfaceContainer)
    val indicatorColor by rememberUpdatedState(if (dark) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.1f))

    val tabsBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    val onSelectState by rememberUpdatedState(onSelect)
    val onReselectState by rememberUpdatedState(onReselect)
    val tapSlopPx = with(LocalDensity.current) { TapSlop.toPx() }

    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val totalWidthPx = constraints.maxWidth.toFloat()
        val tabWidthPx = (totalWidthPx - with(density) { BarPadding.toPx() * 2 }) / tabsCount
        val totalWidth by rememberUpdatedState(totalWidthPx)
        val tabWidth by rememberUpdatedState(tabWidthPx)

        // The bar nudges toward the finger like a rubber band while it is dragged.
        val offsetAnimation = remember { Animatable(0f) }
        val rubberBandPx = with(density) { RubberBand.toPx() }
        val panelOffset by remember(rubberBandPx) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / totalWidth.coerceAtLeast(1f)).fastCoerceIn(-1f, 1f)
                rubberBandPx * fraction.sign * EaseOut.transform(abs(fraction))
            }
        }

        var currentIndex by remember { mutableIntStateOf(selectedIndex) }
        val settle = remember { spring<Float>(1f, 300f, 0.5f) }

        val drag =
            remember(animationScope, tabsCount, density, isLtr, tapSlopPx) {
                // Presses and taps on the bar all arrive here (the indicator is draggable), so a tap on
                // the tab that is already selected is told apart by the finger barely moving.
                var travelled = 0f
                DampedDragAnimation(
                    animationScope = animationScope,
                    initialValue = selectedIndex.toFloat(),
                    valueRange = 0f..(tabsCount - 1).toFloat(),
                    visibilityThreshold = 0.001f,
                    initialScale = 1f,
                    pressedScale = 78f / 56f,
                    onDragStarted = { position ->
                        travelled = 0f
                        val inner = tabWidth
                        if (inner > 0f) {
                            val x = if (isLtr) position.x else totalWidth - position.x
                            val index = ((x - with(density) { BarPadding.toPx() }) / inner).toInt().coerceIn(0, tabsCount - 1)
                            updateValue(index.toFloat())
                        }
                    },
                    onDragStopped = {
                        val target = targetValue.roundToInt().coerceIn(0, tabsCount - 1)
                        if (currentIndex != target) {
                            currentIndex = target
                            onSelectState(target)
                        } else if (travelled < tapSlopPx) {
                            onReselectState(target)
                        }
                        updateValue(target.toFloat())
                        animationScope.launch { offsetAnimation.animateTo(0f, settle) }
                    },
                    onDragCancelled = {
                        updateValue(currentIndex.toFloat())
                        animationScope.launch { offsetAnimation.animateTo(0f, settle) }
                    },
                    onDrag = { _, dragAmount ->
                        travelled += abs(dragAmount.x)
                        if (tabWidth > 0f && dragAmount.x != 0f) {
                            updateValue((targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f).coerceIn(valueRange))
                            animationScope.launch { offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x) }
                        }
                    },
                )
            }

        // Selection changed from outside (another route to a tab, state restored): follow it.
        LaunchedEffect(selectedIndex) {
            if (currentIndex != selectedIndex) {
                currentIndex = selectedIndex
                drag.animateToValue(selectedIndex.toFloat())
            }
        }

        val interactiveHighlight =
            remember(animationScope, drag, isLtr) {
                InteractiveHighlight(animationScope = animationScope) { size, _ ->
                    Offset(
                        if (isLtr) {
                            (drag.value + 0.5f) * tabWidth + panelOffset
                        } else {
                            size.width - (drag.value + 0.5f) * tabWidth + panelOffset
                        },
                        size.height / 2f,
                    )
                }
            }
        val capsuleSource = rememberGlassSource(surfaceBackdrop)
        val accentSource = rememberGlassSource(surfaceBackdrop)
        val indicatorSource = rememberGlassSource(surfaceBackdrop, sample = rememberCombinedBackdrop(surfaceBackdrop, tabsBackdrop))

        // 1. The capsule with the tabs in their normal color. It takes all the touches.
        Row(
            Modifier
                .selectableGroup()
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = capsuleSource,
                    shape = { CircleShape },
                    effects = {
                        if (glass) {
                            vibrancy()
                            blur(8.dp.toPx())
                            lens(24.dp.toPx(), 24.dp.toPx())
                        }
                    },
                    highlight = if (glass) ({ Highlight.Default }) else null,
                    layerBlock = {
                        val scale = lerp(1f, 1f + 16.dp.toPx() / size.width.coerceAtLeast(1f), drag.pressProgress)
                        scaleX = scale
                        scaleY = scale
                    },
                    onDrawSurface = { drawRect(containerColor) },
                ).then(capsuleSource.tracker)
                .then(interactiveHighlight.modifier)
                .then(interactiveHighlight.gestureModifier)
                .then(drag.modifier)
                .height(GlassTabBarDefaults.Height)
                .fillMaxWidth()
                .padding(BarPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalContentColor provides tabColor) { content() }
        }

        // 2. The same capsule with accent colored tabs, invisible; recorded as a backdrop so the
        // indicator can show the selected tab recolored (and magnified) through its lens.
        CompositionLocalProvider(
            LocalGlassTabScale provides { lerp(1f, 1.2f, drag.pressProgress) },
            LocalContentColor provides accentColor,
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer { translationX = panelOffset }
                    .drawBackdrop(
                        backdrop = accentSource,
                        shape = { CircleShape },
                        effects = {
                            if (glass) {
                                vibrancy()
                                blur(8.dp.toPx())
                                lens(24.dp.toPx() * drag.pressProgress, 24.dp.toPx() * drag.pressProgress)
                            }
                        },
                        highlight = null,
                        onDrawSurface = { drawRect(containerColor) },
                    ).then(accentSource.tracker)
                    .then(interactiveHighlight.modifier)
                    .height(IndicatorHeight)
                    .fillMaxWidth()
                    .padding(horizontal = BarPadding),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }

        // 3. The indicator: a lens over the accent copy, following the finger.
        Box(
            Modifier
                .padding(horizontal = BarPadding)
                .graphicsLayer {
                    val offset = drag.value * tabWidth
                    translationX = if (isLtr) offset + panelOffset else -offset + panelOffset
                }.drawBackdrop(
                    backdrop = indicatorSource,
                    shape = { CircleShape },
                    effects = {
                        val progress = drag.pressProgress
                        lens(10.dp.toPx() * progress, 14.dp.toPx() * progress, chromaticAberration = true)
                    },
                    highlight = { Highlight.Default.copy(alpha = drag.pressProgress) },
                    shadow = { Shadow(alpha = drag.pressProgress) },
                    innerShadow = { InnerShadow(radius = 8.dp * drag.pressProgress, alpha = drag.pressProgress) },
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = drag.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val progress = drag.pressProgress
                        drawRect(indicatorColor, alpha = 1f - progress)
                        drawRect(Color.Black.copy(alpha = 0.03f * progress))
                    },
                ).then(indicatorSource.tracker)
                .height(IndicatorHeight)
                .fillMaxWidth(1f / tabsCount),
        )
    }
}

/** One tab of a [GlassTabBar]: an icon over a label, filling an equal share of the bar. */
@Composable
fun RowScope.GlassTab(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scale = LocalGlassTabScale.current
    Column(
        modifier
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.Tab
                onClick {
                    onClick()
                    true
                }
            }.fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            },
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

package app.damail.android.core.ui.component

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.R
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GradientBar
import app.damail.android.core.ui.component.glass.LocalPageBackdrop
import app.damail.android.core.ui.component.glass.recordPage
import app.damail.android.core.ui.component.glass.rememberPageBackdrop
import app.damail.android.core.ui.navigation.LocalTabReselect
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalPageColor
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** What the page looks like behind its content; see [app.damail.android.core.ui.theme.LocalPageColor]. */
enum class PageStyle {
    /** Grey page, content in rounded cards (mailboxes, settings, overview). */
    Grouped,

    /** White page, content edge to edge (thread list, message, composer, chat). */
    Plain,
}

/**
 * The collapsing title of the page around the content, null on pages without one. Pull-to-refresh sits between the list
 * and the page and would take every downward drag at the top of the list for itself, so a collapsed title could never be
 * pulled open again: hand it this (`PullToRefresh(topAppBarScrollBehavior = …)`) and the title goes first.
 */
val LocalPageScrollBehavior = staticCompositionLocalOf<ScrollBehavior?> { null }

/** Metrics of the floating bottom toolbar of a page. */
object PageToolbarDefaults {
    val SideMargin = 20.dp
    val BottomGap = 8.dp

    /** Between the toolbar and the end of the scrolled content. */
    val ContentGap = 12.dp

    /** Space the toolbar takes above the navigation bar inset. */
    val Occupied: Dp = GlassDefaults.ToolbarButton + BottomGap + ContentGap
}

/**
 * Standard page (ADR 0028): glass buttons on a transparent bar, a 34 sp title that collapses into it, content that runs
 * under both bars, and optionally a floating glass toolbar at the bottom.
 *
 *  - [largeTitle] = false: only the small centered title (message, composer, chat, forms). No nested scroll is
 *    installed then: a connection without a bar to drive consumes every upward drag (docs/mistakes.md).
 *  - [navigationIcon] and [actions] are each wrapped in a glass capsule; [groupActions] = false leaves the actions as
 *    they are, for pages that pass their own glass controls.
 *  - [bottomToolbar]: glass controls in a row over the bottom edge (`GlassIconButton`, `GlassGroup`,
 *    `GlassSearchButton`). The padding given to [content] already keeps the last row clear of it.
 *  - [bottomBar]: a bar of its own height over the content (the chat's input); glass in it samples the page as well.
 *  - [barContent]: pinned under the title (the category tabs of the inbox).
 *  - [bottomInset]: tab roots pass the space the tab bar occupies.
 *
 * Scrollable content takes the padding as `contentPadding`, so it scrolls beneath the bars and dissolves into the
 * gradient behind them. [blurBar] = false is **required** for any page that contains a WebView: with blur on the content
 * is recorded into an offscreen layer, and a WebView drawn there crashes natively in hwui.
 */
@Composable
fun PageScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    largeTitle: Boolean = true,
    style: PageStyle = PageStyle.Grouped,
    bottomInset: Dp = 0.dp,
    blurBar: Boolean = true,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    groupActions: Boolean = true,
    barContent: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    bottomToolbar: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    if (largeTitle) {
        // A re-tap on this page's tab (tab roots only) scrolls the list to the top; the collapsed
        // title follows it back open, which a programmatic scroll would not do through nested scroll.
        val reselect = LocalTabReselect.current
        LaunchedEffect(reselect, scrollBehavior) {
            reselect.collect {
                val state = scrollBehavior.state
                animate(initialValue = state.heightOffset, targetValue = 0f) { value, _ -> state.heightOffset = value }
                state.contentOffset = 0f
            }
        }
    }
    val pageColor = if (style == PageStyle.Plain) MiuixTheme.colorScheme.background else MiuixTheme.colorScheme.surface
    val backdrop = if (blurBar) rememberPageBackdrop(pageColor) else null
    // Height of the bar with its title fully open. Written while the bar is measured, before the content is composed.
    val openBarHeight = remember { mutableIntStateOf(0) }
    Scaffold(
        modifier = modifier,
        containerColor = pageColor,
        topBar = {
            CompositionLocalProvider(LocalPageBackdrop provides backdrop, LocalPageColor provides pageColor) {
                GradientBar(
                    backdrop,
                    pageColor,
                    Modifier.layout { measurable, constraints ->
                        val bar = measurable.measure(constraints)
                        openBarHeight.intValue = bar.height - if (largeTitle) scrollBehavior.titleOffset() else 0
                        layout(bar.width, bar.height) { bar.place(0, 0) }
                    },
                ) {
                    AppTopBar(
                        title = title,
                        subtitle = subtitle,
                        leading = {
                            if (navigationIcon != null) {
                                navigationIcon()
                            } else if (onBack != null) {
                                BackButton(onBack)
                            }
                        },
                        actions = actions,
                        groupActions = groupActions,
                        scrollBehavior = if (largeTitle) scrollBehavior else null,
                        bottomContent = barContent,
                    )
                }
            }
        },
        bottomBar = {
            CompositionLocalProvider(LocalPageBackdrop provides backdrop, LocalPageColor provides pageColor, content = bottomBar)
        },
        floatingActionButton = floatingActionButton,
    ) { inner ->
        val direction = LocalLayoutDirection.current
        // `inner` changes with every pixel the title moves. The page is composed again only for what does not: its sides, and
        // the bar with the title open. The title moving moves the content instead ([followTitle]).
        val start by remember(inner, direction) { derivedStateOf { inner.calculateStartPadding(direction) } }
        val end by remember(inner, direction) { derivedStateOf { inner.calculateEndPadding(direction) } }
        val bottom by remember(inner) { derivedStateOf { inner.calculateBottomPadding() } }
        // The inset below the content: the bottom bar, the tab bar (its inset already includes the navigation bar's; do
        // not count it twice) or the floating toolbar.
        val base = maxOf(bottom, bottomInset)
        val padding =
            PaddingValues(
                start = start,
                top = with(LocalDensity.current) { openBarHeight.intValue.toDp() },
                end = end,
                bottom = base + if (bottomToolbar != null) PageToolbarDefaults.Occupied else 0.dp,
            )
        CompositionLocalProvider(
            LocalPageColor provides pageColor,
            LocalPageScrollBehavior provides if (largeTitle) scrollBehavior else null,
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (largeTitle) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier)
                        .recordPage(backdrop)
                        .then(if (largeTitle) Modifier.followTitle(scrollBehavior) else Modifier),
                ) {
                    content(padding)
                }
                if (bottomToolbar != null) {
                    CompositionLocalProvider(LocalPageBackdrop provides backdrop) {
                        BottomToolbar(base, pageColor, bottomToolbar)
                    }
                } else if (bottomInset > 0.dp) {
                    BottomFade(bottomInset, pageColor)
                }
            }
        }
    }
}

/**
 * The content of a page with a collapsing title: moved up by as much as the title is scrolled away, and that much taller, so its
 * bottom edge stays where it is. The title and the content read the same value in the same layout pass. Passing the bar's current
 * height as padding instead composes the whole page for every pixel, and one frame late: the bar has to be measured first.
 */
private fun Modifier.followTitle(scrollBehavior: ScrollBehavior): Modifier = layout { measurable, constraints ->
    val offset = scrollBehavior.titleOffset()
    val content = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight - offset))
    layout(constraints.maxWidth, constraints.maxHeight) { content.place(0, offset) }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(DamailIcons.Back, contentDescription = stringResource(R.string.common_back), modifier = Modifier.size(22.dp))
    }
}

/** Behind the controls floating over the bottom edge: rows dissolve before they reach the gesture bar. */
@Composable
private fun BoxScope.BottomFade(height: Dp, pageColor: Color) {
    val fade =
        remember(pageColor) {
            Brush.verticalGradient(
                0f to pageColor.copy(alpha = 0f),
                0.55f to pageColor.copy(alpha = 0.7f),
                1f to pageColor.copy(alpha = 0.96f),
            )
        }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height).background(fade))
}

@Composable
private fun BoxScope.BottomToolbar(inset: Dp, pageColor: Color, content: @Composable RowScope.() -> Unit) {
    BottomFade(inset + PageToolbarDefaults.Occupied, pageColor)
    Row(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(horizontal = PageToolbarDefaults.SideMargin)
            .padding(bottom = inset + PageToolbarDefaults.BottomGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** Placeholder used by feature stubs until the screen is implemented. */
@Composable
fun PlaceholderPage(title: String, onBack: (() -> Unit)?, bottomInset: Dp = 0.dp) {
    PageScaffold(title = title, onBack = onBack, bottomInset = bottomInset) { padding ->
        EmptyState(stringResource(R.string.common_empty), Modifier.padding(padding))
    }
}

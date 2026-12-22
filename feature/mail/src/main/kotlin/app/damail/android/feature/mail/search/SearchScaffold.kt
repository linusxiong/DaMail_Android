package app.damail.android.feature.mail.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.glass.GradientBar
import app.damail.android.core.ui.component.glass.LocalPageBackdrop
import app.damail.android.core.ui.component.glass.rememberGlassBackdrop
import app.damail.android.core.ui.theme.LocalPageColor
import com.kyant.backdrop.backdrops.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Space the bars take, written while they are measured: the content follows the keyboard without recomposing. */
@Stable
private class BarPadding : PaddingValues {
    var start by mutableStateOf(0.dp)
    var top by mutableStateOf(0.dp)
    var end by mutableStateOf(0.dp)
    var bottom by mutableStateOf(0.dp)

    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = if (layoutDirection == LayoutDirection.Ltr) start else end

    override fun calculateTopPadding(): Dp = top

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = if (layoutDirection == LayoutDirection.Ltr) end else start

    override fun calculateBottomPadding(): Dp = bottom
}

/**
 * Page frame of the search (`PageScaffold` always keeps the row of its title and its toolbar does not ride on the
 * keyboard). [topBar] sits under the status bar over the same gradient as every page; with nothing in it only the status
 * bar fades. [bottomBar] places itself, insets included ([SearchBottomBar], the selection bar). Both are measured first,
 * so [content] gets its padding in the same frame and scrolls beneath them.
 */
@Composable
internal fun SearchScaffold(
    topBar: @Composable ColumnScope.() -> Unit,
    bottomBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    val pageColor = MiuixTheme.colorScheme.background
    val backdrop = rememberGlassBackdrop(pageColor)
    val padding = remember { BarPadding() }
    val sides = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Layout(
        contents =
        listOf(
            {
                // The empty graphicsLayer: see PageScaffold (recording and screen share one render node).
                Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop).graphicsLayer { } else Modifier)) {
                    CompositionLocalProvider(LocalPageColor provides pageColor) { content(padding) }
                }
            },
            {
                CompositionLocalProvider(LocalPageBackdrop provides backdrop, LocalPageColor provides pageColor) {
                    GradientBar(backdrop, pageColor) {
                        Column(Modifier.fillMaxWidth().windowInsetsPadding(topInsets), content = topBar)
                    }
                }
            },
            {
                CompositionLocalProvider(LocalPageBackdrop provides backdrop, LocalPageColor provides pageColor, content = bottomBar)
            },
        ),
        modifier = modifier.fillMaxSize().background(pageColor),
    ) { (contentM, topM, bottomM), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val loose = Constraints(maxWidth = width, maxHeight = height)
        val top = topM.map { it.measure(loose) }
        val bottom = bottomM.map { it.measure(loose) }
        val bottomHeight = bottom.maxOfOrNull { it.height } ?: 0
        padding.start =
            (
                if (layoutDirection ==
                    LayoutDirection.Ltr
                ) {
                    sides.getLeft(this, layoutDirection)
                } else {
                    sides.getRight(this, layoutDirection)
                }
                ).toDp()
        padding.end =
            (
                if (layoutDirection ==
                    LayoutDirection.Ltr
                ) {
                    sides.getRight(this, layoutDirection)
                } else {
                    sides.getLeft(this, layoutDirection)
                }
                ).toDp()
        padding.top = (top.maxOfOrNull { it.height } ?: 0).toDp()
        padding.bottom = bottomHeight.toDp()
        val body = contentM.map { it.measure(Constraints.fixed(width, height)) }
        layout(width, height) {
            body.forEach { it.place(0, 0) }
            top.forEach { it.place(0, 0) }
            bottom.forEach { it.place(0, height - it.height) }
        }
    }
}

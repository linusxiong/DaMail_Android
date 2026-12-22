package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.glass.GlassGroup
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** Height of the row with the buttons and the small title. */
private val BarHeight = 60.dp

/** Page margin shared by the bar, large titles, cards and list text. */
val PageMargin = 16.dp

/**
 * The iOS navigation bar: a row of glass buttons with a centered 17 sp title, and with [scrollBehavior] a 34 sp bold
 * title (and subtitle) underneath that scrolls away with the content while the small one fades in. It has no background;
 * `PageScaffold` puts a gradient behind it. The collapse state is read in layout and draw only.
 *
 * [groupActions]: wrap [actions] in one glass capsule. Pages that need separate buttons ("Select" next to a round
 * "More") turn it off and pass glass controls themselves.
 */
@Composable
internal fun AppTopBar(
    title: String,
    subtitle: String,
    leading: @Composable RowScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
    groupActions: Boolean,
    scrollBehavior: ScrollBehavior?,
    bottomContent: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
    ) {
        BarRow(
            leading = { GlassGroup(content = leading) },
            title = { SmallTitle(title, if (scrollBehavior == null) subtitle else "", scrollBehavior) },
            actions = {
                if (groupActions) GlassGroup(content = actions) else SeparateActions(actions)
            },
        )
        if (scrollBehavior != null) LargeTitle(title, subtitle, scrollBehavior)
        bottomContent()
    }
}

@Composable
private fun SeparateActions(actions: @Composable RowScope.() -> Unit) {
    androidx.compose.foundation.layout.Row(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = actions,
    )
}

/** Buttons at the edges, the title centered on the page unless a button is in the way. */
@Composable
private fun BarRow(leading: @Composable () -> Unit, title: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Layout(
        contents = listOf(leading, title, actions),
        modifier = Modifier.fillMaxWidth(),
    ) { (leadingM, titleM, actionsM), constraints ->
        val margin = PageMargin.roundToPx()
        val gap = 8.dp.roundToPx()
        val height = BarHeight.roundToPx()
        val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = height)
        val start = leadingM.map { it.measure(loose) }
        val end = actionsM.map { it.measure(loose) }
        val startWidth = margin + (start.maxOfOrNull { it.width } ?: 0).let { if (it > 0) it + gap else 0 }
        val endWidth = margin + (end.maxOfOrNull { it.width } ?: 0).let { if (it > 0) it + gap else 0 }
        val available = (constraints.maxWidth - startWidth - endWidth).coerceAtLeast(0)
        val middle = titleM.map { it.measure(Constraints(maxWidth = available, maxHeight = height)) }
        layout(constraints.maxWidth, height) {
            start.forEach { it.placeRelative(margin, (height - it.height) / 2) }
            end.forEach { it.placeRelative(constraints.maxWidth - margin - it.width, (height - it.height) / 2) }
            middle.forEach {
                val x = ((constraints.maxWidth - it.width) / 2).coerceIn(
                    startWidth,
                    maxOf(
                        startWidth,
                        constraints.maxWidth - endWidth - it.width,
                    ),
                )
                it.placeRelative(x, (height - it.height) / 2)
            }
        }
    }
}

@Composable
private fun SmallTitle(title: String, subtitle: String, scrollBehavior: ScrollBehavior?) {
    Column(
        Modifier.graphicsLayer {
            alpha = if (scrollBehavior == null) 1f else ((scrollBehavior.state.collapsedFraction - 0.6f) / 0.4f).coerceIn(0f, 1f)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // A page may have only the small line (the message count of a conversation): no empty line above it then.
        if (title.isNotEmpty()) {
            Text(
                title,
                modifier = if (scrollBehavior == null) Modifier.semantics { heading() } else Modifier,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (subtitle.isNotEmpty()) {
            Text(
                subtitle,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * How far the large title is scrolled away, in whole pixels: 0 down to minus its height. For layout only. Whatever follows the
 * title has to use this one value, or it ends up a pixel off.
 */
internal fun ScrollBehavior.titleOffset(): Int = state.heightOffset.coerceIn(state.heightOffsetLimit, 0f).roundToInt()

@Composable
private fun LargeTitle(title: String, subtitle: String, scrollBehavior: ScrollBehavior) {
    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val state = scrollBehavior.state
                val limit = -placeable.height.toFloat()
                if (state.heightOffsetLimit != limit) state.heightOffsetLimit = limit
                val offset = scrollBehavior.titleOffset()
                layout(placeable.width, placeable.height + offset) { placeable.place(0, offset) }
            },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = 1f - (scrollBehavior.state.collapsedFraction / 0.7f).coerceIn(0f, 1f) }
                .padding(start = PageMargin, end = PageMargin, bottom = 10.dp),
        ) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                fontSize = 34.sp,
                lineHeight = 41.sp,
                letterSpacing = (-0.01).em,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

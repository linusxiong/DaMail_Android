package app.damail.android.feature.home.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.RowChevron
import app.damail.android.core.ui.component.groupColor
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.AppleColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.NumberFormat
import app.damail.android.core.ui.R as UiR

/** List padding: the scaffold's insets plus a little air above the first and below the last item. */
internal fun PaddingValues.listPadding(direction: LayoutDirection, top: Dp = 4.dp, bottom: Dp = 20.dp) = PaddingValues(
    start = calculateStartPadding(direction),
    top = calculateTopPadding() + top,
    end = calculateEndPadding(direction),
    bottom = calculateBottomPadding() + bottom,
)

@Composable
internal fun rememberListPadding(padding: PaddingValues): PaddingValues {
    val direction = LocalLayoutDirection.current
    return remember(padding, direction) { padding.listPadding(direction) }
}

/** `onOpen(route)` for screens that only navigate. */
@Composable
internal fun rememberOpen(): (Route) -> Unit {
    val navigator = LocalNavigator.current
    return remember(navigator) { { route: Route -> navigator.push(route) } }
}

@Composable
internal fun rememberNumberFormat(): NumberFormat = remember { NumberFormat.getIntegerInstance() }

/** One tile of a [TileGrid]. [highlight] colors the number as a call for attention. */
internal class Tile(
    val key: String,
    val title: String,
    val value: String,
    val icon: ImageVector,
    val tint: Color,
    val highlight: Boolean = false,
    val footnote: String? = null,
    val onClick: (() -> Unit)? = null,
)

/** Between two tiles, and between the cards of a page without group headers. */
internal val CardGap = 12.dp

/** Tiles two per row, equally high within a row; the last of an odd number takes the whole row. */
@Composable
internal fun TileGrid(tiles: List<Tile>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(CardGap)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                row.forEach { tile -> StatTile(tile, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

/** Small colored icon and grey label over a big number. */
@Composable
private fun StatTile(tile: Tile, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(GroupDefaults.Corner))
            .background(groupColor())
            .then(if (tile.onClick != null) Modifier.clickable(role = Role.Button, onClick = tile.onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        // A label of two lines (large text) in one tile leaves the numbers of the row on one line.
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(tile.icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tile.tint)
            Text(
                tile.title,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(Modifier.padding(top = 6.dp)) {
            Text(
                tile.value,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                color = if (tile.highlight) colors.primary else colors.onSurface,
                maxLines = 1,
            )
            if (tile.footnote != null) {
                Text(
                    tile.footnote,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Blue text button at the end of a `GroupHeader`. */
@Composable
internal fun HeaderAction(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(start = 12.dp),
        fontSize = 16.sp,
        lineHeight = 21.sp,
        color = MiuixTheme.colorScheme.primary,
        maxLines = 1,
    )
}

/** A card with its title inside, for charts and rankings. */
@Composable
internal fun ChartCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GroupCard(modifier) {
        Text(
            title,
            Modifier
                .fillMaxWidth()
                .padding(start = GroupDefaults.Inset, end = GroupDefaults.Inset, top = 16.dp, bottom = 6.dp)
                .semantics { heading() },
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

/** One phrase in place of the rows of a list that is empty. */
@Composable
internal fun EmptyRow(text: String, inset: Dp = GroupDefaults.Inset) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 15.dp),
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

/** Date and chevron at the end of a row's first line, as in the thread list. */
@Composable
internal fun RowDate(text: String) {
    Text(
        text,
        Modifier.padding(start = 8.dp),
        fontSize = 14.sp,
        lineHeight = 19.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = 1,
    )
    RowChevron(Modifier.padding(start = 2.dp))
}

/** One row of a ranking: label, value and a proportional bar. */
internal class BarEntry(val key: String, val label: String, val value: Int, val detail: String? = null, val onClick: (() -> Unit)? = null)

/**
 * Ranking with proportional bars. All of them count received mail, so all are in the color received mail has in the
 * trend chart. [total] adds a percentage next to the value. Lists are short (≤ 10), so no lazy list.
 */
@Composable
internal fun BarList(entries: List<BarEntry>, modifier: Modifier = Modifier, total: Int? = null, inset: Dp = GroupDefaults.Inset) {
    val numbers = rememberNumberFormat()
    val max = (entries.maxOfOrNull { it.value } ?: 0).coerceAtLeast(1)
    val colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = AppleColors.Blue)
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        entries.forEach { entry ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (entry.onClick != null) Modifier.clickable(role = Role.Button, onClick = entry.onClick) else Modifier)
                    .padding(horizontal = inset, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.label,
                        Modifier.weight(1f),
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val percent = if (total != null && total > 0) " · ${(entry.value * 100f / total).toInt()}%" else ""
                    Text(
                        numbers.format(entry.value) + percent,
                        Modifier.padding(start = 12.dp),
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        color = muted,
                        maxLines = 1,
                    )
                    if (entry.onClick != null) RowChevron(Modifier.padding(start = 2.dp))
                }
                LinearProgressIndicator(progress = entry.value.toFloat() / max, colors = colors)
                if (entry.detail != null) {
                    Text(entry.detail, fontSize = 13.sp, lineHeight = 18.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Colored dot for chart legends. */
@Composable
internal fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

/** AI brief as plain text; [maxLines] truncates it where it is only a teaser. */
@Composable
internal fun SummaryText(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    fontSize: TextUnit = 17.sp,
    lineHeight: TextUnit = 26.sp,
    color: Color = MiuixTheme.colorScheme.onSurface,
) {
    val display = remember(text) { summaryDisplay(text) }
    Text(
        display,
        modifier,
        fontSize = fontSize,
        lineHeight = lineHeight,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Loading indicator for one block inside a scrolling list (the full-screen one needs bounded height). */
@Composable
internal fun InlineLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary)
    }
}

/** One-sentence error with a retry button for one block inside a scrolling list. */
@Composable
internal fun InlineError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
        TextButton(text = stringResource(UiR.string.common_retry), onClick = onRetry)
    }
}

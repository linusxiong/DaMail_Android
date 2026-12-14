package app.damail.android.feature.home.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.home.R
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import java.text.NumberFormat
import app.damail.android.core.ui.R as UiR

/** Horizontal page margin shared by the cards of every screen in this module. */
internal val PageMargin = 12.dp

/** List padding: the scaffold's insets plus a little air above the first and below the last item. */
internal fun PaddingValues.listPadding(direction: LayoutDirection, top: Dp = 8.dp, bottom: Dp = 16.dp) = PaddingValues(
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

/**
 * Pull to refresh around a scrolling list. [onRefresh] runs in a coroutine; the indicator stays until it returns.
 * Background refreshes (opening the screen, live events) do not show it.
 */
@Composable
internal fun PullRefresh(onRefresh: suspend () -> Unit, contentPadding: PaddingValues, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    val texts =
        listOf(
            stringResource(R.string.home_pull_down),
            stringResource(R.string.home_pull_release),
            stringResource(R.string.home_pull_refreshing),
            stringResource(R.string.home_pull_done),
        )
    PullToRefresh(
        isRefreshing = pulling,
        onRefresh = {
            if (!pulling) {
                pulling = true
                scope.launch {
                    try {
                        onRefresh()
                    } finally {
                        pulling = false
                    }
                }
            }
        },
        pullToRefreshState = rememberPullToRefreshState(),
        contentPadding = contentPadding,
        refreshTexts = texts,
        content = content,
    )
}

/** Big number with a title, optionally tappable. [highlight] colors the number as a call for attention. */
@Composable
internal fun StatTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    footnote: String? = null,
    footnoteColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    onClick: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        pressFeedbackType = if (onClick != null) PressFeedbackType.Sink else PressFeedbackType.None,
        showIndication = onClick != null,
        onClick = onClick,
    ) {
        Text(
            title,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlight) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        if (footnote != null) Text(footnote, fontSize = 12.sp, color = footnoteColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One tile of a [TileGrid]. */
internal class Tile(
    val key: String,
    val title: String,
    val value: String,
    val highlight: Boolean = false,
    val footnote: String? = null,
    val footnoteColor: Color = Color.Unspecified,
    val onClick: (() -> Unit)? = null,
)

/** Tiles two per row. Plain rows: there are never more than a handful. */
@Composable
internal fun TileGrid(tiles: List<Tile>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(PageMargin)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PageMargin)) {
                row.forEach { tile ->
                    StatTile(
                        tile.title,
                        tile.value,
                        Modifier.weight(1f),
                        tile.highlight,
                        tile.footnote,
                        tile.footnoteColor.takeIf { it != Color.Unspecified } ?: MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        tile.onClick,
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A section: small title, optional trailing action text, and a card around [content]. */
@Composable
internal fun Section(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SmallTitle(title, Modifier.weight(1f))
            if (action != null && onAction != null) {
                Text(
                    action,
                    modifier = Modifier.clickable(onClick = onAction).padding(horizontal = 28.dp, vertical = 14.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
        }
        Card(Modifier.fillMaxWidth().padding(horizontal = PageMargin)) { content() }
    }
}

/** One row of a ranking: label, value and a proportional bar. */
internal class BarEntry(val key: String, val label: String, val value: Int, val detail: String? = null, val onClick: (() -> Unit)? = null)

/** Ranking with proportional bars. [total] adds a percentage next to the value. Lists are short (≤ 10), so no lazy list. */
@Composable
internal fun BarList(entries: List<BarEntry>, modifier: Modifier = Modifier, total: Int? = null) {
    val numbers = rememberNumberFormat()
    val max = (entries.maxOfOrNull { it.value } ?: 0).coerceAtLeast(1)
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        entries.forEach { entry ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (entry.onClick != null) Modifier.clickable(onClick = entry.onClick) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.label, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val percent = if (total != null && total > 0) " · ${(entry.value * 100f / total).toInt()}%" else ""
                    Text(
                        numbers.format(entry.value) + percent,
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
                LinearProgressIndicator(progress = entry.value.toFloat() / max)
                if (entry.detail != null) {
                    Text(
                        entry.detail,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Colored dot for chart legends. */
@Composable
internal fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

/** AI brief as plain text; [maxLines] truncates it where it is only a teaser. */
@Composable
internal fun SummaryText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val display = remember(text) { summaryDisplay(text) }
    Text(display, modifier, fontSize = 15.sp, lineHeight = 22.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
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

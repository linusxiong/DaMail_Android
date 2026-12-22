package app.damail.android.feature.home.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.AnalyticsPoint
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.feature.home.R
import app.damail.android.feature.home.common.LegendDot
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisGuidelineComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.CartesianLayerPadding
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.VicoTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Series colors. Blue and pink are the pair of `AppleColors` that passes the palette checks (color-blind separation and
 * contrast) on white and on the dark card alike; orange or green beside the blue is too faint on white.
 */
internal val ReceivedColor = AppleColors.Blue
internal val SentColor = AppleColors.Pink

@Composable
internal fun TrendLegend(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LegendDot(ReceivedColor, stringResource(R.string.home_received))
        LegendDot(SentColor, stringResource(R.string.home_sent))
    }
}

/** Space the axis labels bring along; left out of the start padding, their text lines up with the text around the chart. */
internal val ChartLabelPadding = 4.dp

/** Received and sent over time as two lines. Not scrollable or zoomable: the whole range always fits. */
@Composable
internal fun TrendChart(points: List<AnalyticsPoint>, bucket: String, modifier: Modifier = Modifier) {
    if (points.isEmpty()) return
    val textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val gridColor = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.6f)
    val labels = remember(points, bucket) { ChartData.trendLabels(points, bucket, Locale.getDefault()) }
    val step = ChartData.labelStep(labels.size)
    val top = remember(points) { ChartData.axisMax(points.maxOf { maxOf(it.received, it.sent) }).toDouble() }
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(points) {
        producer.runTransaction {
            lineModel {
                series(points.map { it.received })
                series(points.map { it.sent })
            }
        }
    }
    val theme =
        remember(textColor, gridColor) {
            VicoTheme(
                candlestickCartesianLayerColors = VicoTheme.CandlestickCartesianLayerColors(ReceivedColor, textColor, SentColor),
                columnCartesianLayerColors = listOf(ReceivedColor, SentColor),
                lineCartesianLayerColors = listOf(ReceivedColor, SentColor),
                pieChartColors = listOf(ReceivedColor, SentColor),
                lineColor = gridColor,
                textColor = textColor,
            )
        }
    val bottomFormatter =
        remember(labels) { CartesianValueFormatter { _, value, _ -> labels.getOrElse(value.roundToInt()) { "" } } }
    val startFormatter = remember { CartesianValueFormatter { _, value, _ -> value.roundToInt().toString() } }
    ProvideVicoTheme(theme) {
        CartesianChartHost(
            chart =
            rememberCartesianChart(
                rememberLineCartesianLayer(rangeProvider = remember(top) { CartesianLayerRangeProvider.fixed(minY = 0.0, maxY = top) }),
                // The grid is a few faint horizontal hairlines; no axis lines, ticks or vertical lines.
                startAxis =
                VerticalAxis.rememberStart(
                    line = null,
                    tick = null,
                    guideline = rememberAxisGuidelineComponent(thickness = 0.5.dp, shape = RectangleShape),
                    itemPlacer = remember { VerticalAxis.ItemPlacer.count({ ChartData.AXIS_STEPS + 1 }) },
                    valueFormatter = startFormatter,
                ),
                bottomAxis =
                HorizontalAxis.rememberBottom(
                    line = null,
                    tick = null,
                    guideline = null,
                    valueFormatter = bottomFormatter,
                    itemPlacer = remember(step) {
                        HorizontalAxis.ItemPlacer.aligned(spacing = { step }, addExtremeLabelPadding = true)
                    },
                ),
                // The last point has no label of its own that would keep it off the edge.
                layerPadding = remember { { CartesianLayerPadding(unscalableEnd = 10.dp) } },
            ),
            modelProducer = producer,
            modifier = modifier.fillMaxWidth().height(210.dp),
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
        )
    }
}

private const val HEAT_LEVELS = 5
private val HeatCell = 18.dp
private val HeatGap = 2.dp
private val HeatLabelWidth = 32.dp

/**
 * Weekday × hour grid. [grid] is Monday-first (see [ChartData.heatmapGrid]); tapping a cell reports it through
 * [onSelect] as `row * 24 + column` (or -1 when the same cell is tapped again). Drawn in one pass with cached sizes.
 */
@Composable
internal fun Heatmap(
    grid: List<IntArray>,
    rowLabels: List<String>,
    selected: State<Int>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val empty = MiuixTheme.colorScheme.secondaryContainer
    val full = ReceivedColor
    val outline = MiuixTheme.colorScheme.onSurface
    val palette = remember(empty, full) { heatPalette(empty, full) }
    val max = remember(grid) { ChartData.heatMax(grid) }
    val rows = grid.size
    val hours = ChartData.HOURS
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(HeatLabelWidth))
            Row(Modifier.weight(1f)) {
                for (hour in listOf(0, 6, 12, 18)) {
                    Text(hour.toString(), Modifier.weight(6f), fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.width(HeatLabelWidth), verticalArrangement = Arrangement.spacedBy(HeatGap)) {
                rowLabels.forEach { label ->
                    Box(Modifier.height(HeatCell), contentAlignment = Alignment.CenterStart) {
                        Text(label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1)
                    }
                }
            }
            Spacer(
                Modifier
                    .weight(1f)
                    .height(HeatCell * rows + HeatGap * (rows - 1))
                    .pointerInput(rows, hours) {
                        detectTapGestures { tap ->
                            val column = (tap.x / size.width * hours).toInt().coerceIn(0, hours - 1)
                            val row = (tap.y / size.height * rows).toInt().coerceIn(0, rows - 1)
                            onSelect(row * hours + column)
                        }
                    }.drawWithCache {
                        val gap = HeatGap.toPx()
                        val cellW = (size.width - gap * (hours - 1)) / hours
                        val cellH = (size.height - gap * (rows - 1)) / rows
                        val cellSize = Size(cellW, cellH)
                        val radius = CornerRadius(2.dp.toPx())
                        val stroke = Stroke(width = 1.5.dp.toPx())
                        onDrawBehind {
                            for (r in 0 until rows) {
                                val values = grid[r]
                                for (c in 0 until hours) {
                                    val level = ChartData.heatLevel(values[c], max, HEAT_LEVELS)
                                    drawRoundRect(palette[level], Offset(c * (cellW + gap), r * (cellH + gap)), cellSize, radius)
                                }
                            }
                            val cell = selected.value
                            if (cell >= 0) {
                                val r = cell / hours
                                val c = cell % hours
                                drawRoundRect(outline, Offset(c * (cellW + gap), r * (cellH + gap)), cellSize, radius, style = stroke)
                            }
                        }
                    },
            )
        }
    }
}

/** Index 0 is the empty cell color, 1..[HEAT_LEVELS] ramp from a light tint to the full accent. */
private fun heatPalette(empty: Color, full: Color): List<Color> = List(HEAT_LEVELS + 1) { level ->
    if (level == 0) empty else lerp(empty, full, 0.25f + 0.75f * (level - 1) / (HEAT_LEVELS - 1))
}

/** "Less ▢▢▢▢▢ More" strip under the heatmap. */
@Composable
internal fun HeatLegend(less: String, more: String, modifier: Modifier = Modifier) {
    val empty = MiuixTheme.colorScheme.secondaryContainer
    val full = ReceivedColor
    val palette = remember(empty, full) { heatPalette(empty, full) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(less, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        palette.forEach { color -> Box(Modifier.size(12.dp).clip(RoundedCornerShape(2.dp)).background(color)) }
        Text(more, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

package app.damail.android.feature.assistant

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.annotator.AnnotatorSettings
import com.mikepenz.markdown.annotator.annotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.elements.material.MarkdownBasicText
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes

/**
 * A markdown table that shows every cell in full and opens the mail a row is about.
 *
 * The library's table clips every cell to one ellipsized line in columns of a fixed 160 dp, so on a
 * phone "Acme Sound Be…" is all there is to read. Here cells wrap. Column widths follow the content
 * ([tableColumnWidths]): short columns keep their natural width and long ones share what is left, so a
 * four-column table of mails fits a phone. Only a table with too many columns for that scrolls sideways.
 *
 * A row that cites a mail (`[#123]` anywhere in it) is one tap target for that mail, with a pressed state
 * across the whole row; a link inside a cell still handles its own tap first.
 */
@Composable
internal fun AssistantTable(model: MarkdownComponentModel) {
    val content = model.content
    val rows =
        remember(model.node) {
            model.node.children.filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }
        }
    val columns = remember(model.node) { model.node.findChildOfType(GFMElementTypes.HEADER)?.cellCount() ?: 0 }
    if (rows.isEmpty() || columns == 0) return

    val colors = LocalMarkdownColors.current
    val uriHandler = LocalUriHandler.current
    val density = LocalDensity.current
    val openLabel = stringResource(R.string.assistant_open_email)
    val settings = annotatorSettings()
    val dividerWidth = with(density) { 1.dp.toPx() }
    val shape = RoundedCornerShape(CORNER)

    BoxWithConstraints(Modifier.clip(shape).background(colors.tableBackground)) {
        val available = constraints.maxWidth
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            TableGrid(columns, rows.size, available) {
                rows.forEachIndexed { rowIndex, row ->
                    val header = row.type == GFMElementTypes.HEADER
                    val cited = remember(row, content) { firstCitationLinkId(content.substring(row.startOffset, row.endOffset)) }
                    val press = remember(row) { MutableInteractionSource() }
                    val cells = row.children.filter { it.type == GFMTokenTypes.CELL }
                    val last = rowIndex == rows.lastIndex
                    for (column in 0 until columns) {
                        val cell = cells.getOrNull(column)
                        val cellText: AnnotatedString =
                            if (cell == null) {
                                AnnotatedString("")
                            } else {
                                remember(cell, content, settings.linkTextSpanStyle, settings.codeSpanStyle, uriHandler, header) {
                                    buildCell(content, cell, model.typography.table, header, settings)
                                }
                            }
                        val tap =
                            if (cited == null) {
                                Modifier
                            } else {
                                Modifier.clickable(
                                    interactionSource = press,
                                    indication = LocalIndication.current,
                                    onClickLabel = openLabel,
                                    role = Role.Button,
                                ) { uriHandler.openUri("$CITATION_SCHEME$cited") }
                            }
                        Box(
                            Modifier
                                .then(if (last) Modifier else Modifier.drawBehind { bottomRule(colors.dividerColor, dividerWidth) })
                                .then(tap)
                                .padding(horizontal = CELL_PADDING_H, vertical = CELL_PADDING_V),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            MarkdownBasicText(text = cellText, style = model.typography.table)
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.bottomRule(color: Color, width: Float) {
    drawLine(color, Offset(0f, size.height - width / 2), Offset(size.width, size.height - width / 2), strokeWidth = width)
}

private fun ASTNode.cellCount() = children.count { it.type == GFMTokenTypes.CELL }

private fun buildCell(content: String, cell: ASTNode, style: TextStyle, header: Boolean, settings: AnnotatorSettings): AnnotatedString =
    buildAnnotatedString {
        pushStyle((if (header) style.copy(fontWeight = FontWeight.Bold) else style).toSpanStyle())
        buildMarkdownAnnotatedString(content = content, node = cell, annotatorSettings = settings)
        pop()
    }.trimmed()

/** The spaces around `| cell |` belong to the table syntax, not the cell. */
private fun AnnotatedString.trimmed(): AnnotatedString {
    val start = indexOfFirst { !it.isWhitespace() }
    if (start < 0) return AnnotatedString("")
    return subSequence(start, indexOfLast { !it.isWhitespace() } + 1)
}

/**
 * Lays the cells out row by row ([cells] in row-major order, [columns] per row). Column widths come from
 * the cells' natural widths and [availableWidth], row heights from the tallest cell at its column's width.
 */
@Composable
private fun TableGrid(columns: Int, rowCount: Int, availableWidth: Int, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val floor = with(density) { MIN_COLUMN.roundToPx() }
    val cap = with(density) { MAX_COLUMN.roundToPx() }
    Layout(content = content) { measurables, _ ->
        val natural =
            List(columns) { c ->
                (0 until rowCount).maxOf { r -> measurables[r * columns + c].maxIntrinsicWidth(Constraints.Infinity) }
            }
        val widths = tableColumnWidths(natural, availableWidth, floor, cap)
        val heights =
            List(rowCount) { r ->
                (0 until columns).maxOf { c -> measurables[r * columns + c].minIntrinsicHeight(widths[c]) }
            }
        val placeables =
            measurables.mapIndexed { i, m ->
                m.measure(Constraints.fixed(widths[i % columns], heights[i / columns]))
            }
        val xs = widths.runningFold(0) { sum, w -> sum + w }
        val ys = heights.runningFold(0) { sum, h -> sum + h }
        layout(xs.last(), ys.last()) {
            placeables.forEachIndexed { i, p -> p.placeRelative(xs[i % columns], ys[i / columns]) }
        }
    }
}

/**
 * Column widths in pixels for a table whose columns want [natural] widths (their longest cell on one line).
 *
 *  - Everything fits: columns keep their proportions and grow to fill [available].
 *  - Too wide, but every column still fits at [floor] (a column naturally narrower than that keeps its
 *    width): the widest columns give way first, down to a common level, so short columns are not squeezed
 *    while a long one stays wide.
 *  - Even the floors do not fit: the table scrolls sideways with every long column at the floor, the
 *    narrowest width that still reads well (natural widths made long cells a single wide line to scroll).
 */
internal fun tableColumnWidths(natural: List<Int>, available: Int, floor: Int, cap: Int): List<Int> {
    if (natural.isEmpty()) return emptyList()
    val wanted = natural.map { it.coerceIn(1, cap) }
    val total = wanted.sum()
    if (total <= available) {
        val extra = available - total
        return wanted.map { it + (extra.toLong() * it / total).toInt() }
    }
    val floors = wanted.map { minOf(it, floor) }
    if (floors.sum() > available) return floors
    // Largest common level whose widths still fit.
    var low = 0
    var high = wanted.max()
    while (low < high) {
        val mid = (low + high + 1) / 2
        val sum = wanted.indices.sumOf { maxOf(floors[it], minOf(wanted[it], mid)) }
        if (sum <= available) low = mid else high = mid - 1
    }
    return wanted.indices.map { maxOf(floors[it], minOf(wanted[it], low)) }
}

private val CORNER = 12.dp
private val CELL_PADDING_H = 8.dp
private val CELL_PADDING_V = 8.dp

// Wide enough for ordinary words, so text wraps between words instead of inside them.
private val MIN_COLUMN = 120.dp
private val MAX_COLUMN = 220.dp

package app.damail.android.feature.assistant

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.util.openUrl
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.MarkdownElement
import com.mikepenz.markdown.compose.components.MarkdownComponents
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownBulletList
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.compose.elements.MarkdownOrderedList
import com.mikepenz.markdown.compose.elements.listDepth
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.MarkdownAnnotator
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownDimens
import com.mikepenz.markdown.model.MarkdownPadding
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAlertColors
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.parseMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.getTextInNode
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Parsed markdown by source text. Rows scrolling back into view find their text already parsed, so
 * they do not pop in after a blank frame. Streaming intermediates are never stored (they would only
 * push useful entries out).
 */
internal object MarkdownCache {
    private const val MAX_ENTRIES = 48
    private val entries =
        object : LinkedHashMap<String, State>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, State>) = size > MAX_ENTRIES
        }

    fun peek(text: String): State? = synchronized(entries) { entries[text] }

    /** Parses on a background thread; the main thread only ever receives the finished tree. */
    suspend fun parse(text: String, store: Boolean): State {
        peek(text)?.let { return it }
        val parsed = withContext(Dispatchers.Default) { parseMarkdown(text) }
        if (store) synchronized(entries) { entries[text] = parsed }
        return parsed
    }
}

/**
 * Everything that styles and routes an answer's markdown, resolved once per screen (not per row, see
 * docs/spec/performance.md) and replaced only when the theme changes.
 * Links never leave the app unchecked: `[#id]` citations call [onCitation], http(s) opens a Custom Tab,
 * every other scheme is ignored (docs/spec/security.md).
 */
internal class MarkdownStyle(
    val colors: MarkdownColors,
    val typography: MarkdownTypography,
    val uriHandler: UriHandler,
    val padding: MarkdownPadding,
    val dimens: MarkdownDimens,
    val annotator: MarkdownAnnotator,
    val components: MarkdownComponents = assistantComponents,
)

/** What a code block's copy button calls; provided by [AssistantMarkdown] from the screen's actions. */
internal val LocalCodeCopy = staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * The library's defaults, except tables (see [AssistantTable]), code (see [AssistantCodeBlock]) and
 * list markers (a hanging indent that keeps the item text aligned). Stateless, so one instance serves every row.
 */
private val assistantComponents =
    markdownComponents(
        table = { AssistantTable(it) },
        codeFence = { model ->
            MarkdownCodeFence(model.content, model.node, model.typography.code) { code, language, _ -> AssistantCodeBlock(code, language) }
        },
        codeBlock = { model ->
            MarkdownCodeBlock(model.content, model.node, model.typography.code) { code, language, _ -> AssistantCodeBlock(code, language) }
        },
        unorderedList = { model ->
            MarkdownBulletList(
                content = model.content,
                node = model.node,
                style = model.typography.bullet,
                depth = model.listDepth,
                markerModifier = { Modifier.widthIn(min = BULLET_WIDTH) },
            )
        },
        orderedList = { model ->
            MarkdownOrderedList(
                content = model.content,
                node = model.node,
                style = model.typography.ordered,
                depth = model.listDepth,
                markerModifier = { Modifier.widthIn(min = NUMBER_WIDTH) },
            )
        },
    )

internal class AssistantUriHandler(private val context: Context, private val onCitation: (Long) -> Unit) : UriHandler {
    override fun openUri(uri: String) {
        val id = citedMessageIdOf(uri)
        when {
            id != null -> onCitation(id)
            uri.startsWith("https://", ignoreCase = true) || uri.startsWith("http://", ignoreCase = true) -> context.openUrl(uri)
        }
    }
}

@Composable
internal fun rememberMarkdownStyle(uriHandler: UriHandler): MarkdownStyle {
    val colors = rememberMarkdownColors()
    val typography = rememberMarkdownTypography()
    val padding = rememberMarkdownPadding()
    val dimens = markdownDimens(codeBackgroundCornerSize = CODE_CORNER, blockQuoteThickness = QUOTE_BAR, tableCornerSize = CODE_CORNER)
    val link = MiuixTheme.colorScheme.primary
    val annotator = remember(link) { citationAnnotator(link) }
    return remember(colors, typography, padding, dimens, uriHandler, annotator) {
        MarkdownStyle(colors, typography, uriHandler, padding, dimens, annotator)
    }
}

/**
 * An assistant answer rendered as markdown. [text] may grow while streaming: each new text is parsed
 * off the main thread and the previous tree stays on screen meanwhile, so there is no flicker.
 * [onCopy] is what the copy button of a code block calls with the code.
 */
@Composable
internal fun AssistantMarkdown(
    text: String,
    streaming: Boolean,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
    onCopy: (String) -> Unit = {},
) {
    val source = remember(text, streaming) { withCitationLinks(text, streaming) }
    var parsed by remember { mutableStateOf(MarkdownCache.peek(source)) }
    LaunchedEffect(source) { parsed = MarkdownCache.parse(source, store = !streaming) }
    val state = parsed ?: return
    CompositionLocalProvider(LocalUriHandler provides style.uriHandler, LocalCodeCopy provides onCopy) {
        Markdown(
            state,
            colors = style.colors,
            typography = style.typography,
            modifier = modifier,
            padding = style.padding,
            dimens = style.dimens,
            annotator = style.annotator,
            components = style.components,
            success = answerBlocks,
        )
    }
}

/**
 * The blocks of an answer with the spacing of [blockGap] between them. The library puts one fixed gap
 * before every node, line ends included, which adds up to an uneven rhythm and a gap above the first block.
 */
private val answerBlocks: @Composable (State.Success, MarkdownComponents, Modifier) -> Unit = { state, components, modifier ->
    Column(modifier) {
        var previous: IElementType? = null
        state.node.children.forEach { node ->
            if (node.type == MarkdownTokenTypes.EOL) return@forEach
            previous?.let { Spacer(Modifier.height(blockGap(it, node.type))) }
            MarkdownElement(node, components, state.content, includeSpacer = false)
            previous = node.type
        }
    }
}

private val HEADINGS =
    setOf(
        MarkdownElementTypes.ATX_1,
        MarkdownElementTypes.ATX_2,
        MarkdownElementTypes.ATX_3,
        MarkdownElementTypes.ATX_4,
        MarkdownElementTypes.ATX_5,
        MarkdownElementTypes.ATX_6,
        MarkdownElementTypes.SETEXT_1,
        MarkdownElementTypes.SETEXT_2,
    )

/** Space between two neighbouring blocks: a heading gets more above it and sits close to what it introduces. */
internal fun blockGap(previous: IElementType, next: IElementType): Dp = when {
    next in HEADINGS -> HEADING_GAP_ABOVE
    previous in HEADINGS -> HEADING_GAP_BELOW
    else -> BLOCK_GAP
}

/**
 * An inline citation as a small numbered marker in the link colour, raised like a footnote number. It is
 * still a link to `damail-mail://<id>`, so a tap opens the email the way the sources list does. The thin
 * spaces keep neighbouring markers apart and make the target a little wider.
 */
private fun citationAnnotator(link: Color): MarkdownAnnotator {
    val styles =
        TextLinkStyles(
            style = SpanStyle(
                color = link,
                fontSize = 0.75.em,
                fontWeight = FontWeight.SemiBold,
                baselineShift = BaselineShift(MARKER_RAISE),
                textDecoration = TextDecoration.None,
            ),
        )
    return markdownAnnotator { content, child ->
        val marker =
            if (child.type == MarkdownElementTypes.INLINE_LINK) citationMarkerOf(child.getTextInNode(content).toString()) else null
        if (marker == null) {
            false
        } else {
            withLink(LinkAnnotation.Url("$CITATION_SCHEME${marker.messageId}", styles)) {
                append(THIN_SPACE)
                append(marker.number.toString())
                append(THIN_SPACE)
            }
            true
        }
    }
}

@Composable
private fun rememberMarkdownColors(): MarkdownColors {
    val scheme = MiuixTheme.colorScheme
    val text = scheme.onSurface
    val code = scheme.surfaceContainer
    val inlineCode = scheme.surfaceContainerHighest
    val divider = scheme.dividerLine
    val dark = scheme.background.luminance() < DARK_LUMINANCE
    return remember(text, code, inlineCode, divider, dark) {
        DefaultMarkdownColors(
            text = text,
            codeBackground = code,
            inlineCodeBackground = inlineCode,
            dividerColor = divider,
            tableBackground = code,
            alert = markdownAlertColors(darkTheme = dark),
            highlightText = text,
            highlightBackground = inlineCode,
        )
    }
}

/**
 * Body text 16 sp on a 24 sp line; headings clearly larger and bold; code in monospace (13 sp in a block,
 * 14 sp inline next to 16 sp text). The block quote's colour is the colour of its bar, the quote text itself
 * keeps the body colour.
 */
@Composable
private fun rememberMarkdownTypography(): MarkdownTypography {
    val styles = MiuixTheme.textStyles
    val link = MiuixTheme.colorScheme.primary
    val bar = MiuixTheme.colorScheme.onSurfaceVariantActions
    val body = styles.body1
    return remember(body, link, bar) {
        val text = body.copy(fontSize = BODY_SIZE, lineHeight = BODY_LINE)
        val bold = FontWeight.Bold
        val heading = { size: Int, line: Int -> text.copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = bold) }
        val mono = text.copy(fontFamily = FontFamily.Monospace)
        DefaultMarkdownTypography(
            h1 = heading(H1_SIZE, H1_LINE),
            h2 = heading(H2_SIZE, H2_LINE),
            h3 = heading(H3_SIZE, H3_LINE),
            h4 = heading(BODY_SIZE_INT, BODY_LINE_INT),
            h5 = heading(BODY_SIZE_INT, BODY_LINE_INT),
            h6 = heading(BODY_SIZE_INT, BODY_LINE_INT),
            text = text,
            code = mono.copy(fontSize = CODE_SIZE, lineHeight = CODE_LINE),
            inlineCode = mono.copy(fontSize = INLINE_CODE_SIZE),
            quote = text.copy(color = bar),
            paragraph = text,
            ordered = text,
            bullet = text,
            list = text,
            textLink = TextLinkStyles(style = SpanStyle(color = link, textDecoration = TextDecoration.None)),
            table = text.copy(fontSize = TABLE_SIZE, lineHeight = TABLE_LINE),
            alertTitle = text.copy(fontWeight = bold),
        )
    }
}

/** Items 6 dp apart (3 dp above and below each), nested lists stepping in a little, a thin bar for quotes. */
@Composable
private fun rememberMarkdownPadding(): MarkdownPadding = markdownPadding(
    block = BLOCK_GAP,
    list = 0.dp,
    listItemTop = ITEM_GAP / 2,
    listItemBottom = ITEM_GAP / 2,
    listIndent = NESTED_INDENT,
    codeBlock = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    blockQuote = PaddingValues(start = QUOTE_TEXT_START),
    blockQuoteText = PaddingValues(vertical = 2.dp),
    blockQuoteBar = PaddingValues.Absolute(left = QUOTE_BAR / 2, top = 2.dp, right = 0.dp, bottom = 2.dp),
)

internal val BLOCK_GAP = 12.dp
private val HEADING_GAP_ABOVE = 20.dp
private val HEADING_GAP_BELOW = 8.dp
private val ITEM_GAP = 6.dp
private val NESTED_INDENT = 4.dp
private val BULLET_WIDTH = 18.dp
private val NUMBER_WIDTH = 26.dp
private val QUOTE_BAR = 2.dp
private val QUOTE_TEXT_START = 12.dp
internal val CODE_CORNER = 12.dp

private val BODY_SIZE = 16.sp
private val BODY_LINE = 24.sp
private const val BODY_SIZE_INT = 16
private const val BODY_LINE_INT = 24
private const val H1_SIZE = 24
private const val H1_LINE = 32
private const val H2_SIZE = 21
private const val H2_LINE = 29
private const val H3_SIZE = 18
private const val H3_LINE = 26
private val CODE_SIZE = 13.sp
private val CODE_LINE = 20.sp
private val INLINE_CODE_SIZE = 14.sp
private val TABLE_SIZE = 14.sp
private val TABLE_LINE = 20.sp

private const val MARKER_RAISE = 0.3f
private const val THIN_SPACE = '\u2009'
private const val DARK_LUMINANCE = 0.5f

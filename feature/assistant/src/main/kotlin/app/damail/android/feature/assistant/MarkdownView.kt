package app.damail.android.feature.assistant

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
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
import com.mikepenz.markdown.model.NoOpImageTransformerImpl
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAlertColors
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.LeafASTNode
import org.intellij.markdown.ast.getTextInNode
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
 * off the main thread and the previous version stays on screen meanwhile, so there is no flicker.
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
    val links = remember { AnswerLinks() }
    val answer = rememberParsedAnswer(text, streaming, links) ?: return
    // Only hands the theme down: what is drawn are the blocks, so nothing in here may change from one version of the
    // answer to the next (several of the library's composition locals are static).
    val theme = remember(links) { State.Success(NO_NODE, content = "", linksLookedUp = true, referenceLinkHandler = links) }
    CompositionLocalProvider(LocalUriHandler provides style.uriHandler, LocalCodeCopy provides onCopy) {
        Markdown(
            theme,
            colors = style.colors,
            typography = style.typography,
            modifier = modifier,
            padding = style.padding,
            dimens = style.dimens,
            imageTransformer = NO_IMAGES,
            annotator = style.annotator,
            components = style.components,
            success = { _, components, column ->
                Column(column) { answer.blocks.forEach { AnswerBlockView(it, components) } }
            },
        )
    }
}

/**
 * One block with the space above it. The library puts one fixed gap before every node, line ends included, which adds
 * up to an uneven rhythm and a gap above the first block; here it is [blockGap].
 */
@Composable
private fun AnswerBlockView(block: AnswerBlock, components: MarkdownComponents) {
    if (block.gap > 0.dp) Spacer(Modifier.height(block.gap))
    MarkdownElement(block.node, components, block.content, includeSpacer = false)
}

private val NO_NODE = LeafASTNode(MarkdownElementTypes.MARKDOWN_FILE, 0, 0)
private val NO_IMAGES = NoOpImageTransformerImpl()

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
    val code = blockColor()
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

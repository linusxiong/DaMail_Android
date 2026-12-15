package app.damail.android.feature.assistant

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import app.damail.android.core.ui.util.openUrl
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.components.MarkdownComponents
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAlertColors
import com.mikepenz.markdown.model.parseMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val components: MarkdownComponents = assistantComponents,
)

/** The library's defaults, except tables (see [AssistantTable]). Stateless, so one instance serves every row. */
private val assistantComponents = markdownComponents(table = { AssistantTable(it) })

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
    return remember(colors, typography, uriHandler) { MarkdownStyle(colors, typography, uriHandler) }
}

/**
 * An assistant answer rendered as markdown. [text] may grow while streaming: each new text is parsed
 * off the main thread and the previous tree stays on screen meanwhile, so there is no flicker.
 */
@Composable
internal fun AssistantMarkdown(text: String, streaming: Boolean, style: MarkdownStyle, modifier: Modifier = Modifier) {
    val source = remember(text, streaming) { withCitationLinks(text, streaming) }
    var parsed by remember { mutableStateOf(MarkdownCache.peek(source)) }
    LaunchedEffect(source) { parsed = MarkdownCache.parse(source, store = !streaming) }
    val state = parsed ?: return
    CompositionLocalProvider(LocalUriHandler provides style.uriHandler) {
        Box(modifier) {
            Markdown(state, colors = style.colors, typography = style.typography, components = style.components)
        }
    }
}

@Composable
private fun rememberMarkdownColors(): MarkdownColors {
    val scheme = MiuixTheme.colorScheme
    val text = scheme.onSurface
    val code = scheme.surfaceContainer
    val inlineCode = scheme.surfaceContainerHigh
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

@Composable
private fun rememberMarkdownTypography(): MarkdownTypography {
    val styles = MiuixTheme.textStyles
    val link = MiuixTheme.colorScheme.primary
    val body = styles.body1
    val bold = FontWeight.Bold
    return remember(body, styles.body2, link) {
        val mono = body.copy(fontFamily = FontFamily.Monospace, fontSize = styles.footnote1.fontSize)
        DefaultMarkdownTypography(
            h1 = styles.title3.copy(fontWeight = bold),
            h2 = styles.title4.copy(fontWeight = bold),
            h3 = styles.headline1.copy(fontWeight = bold),
            h4 = styles.headline2.copy(fontWeight = bold),
            h5 = styles.headline2.copy(fontWeight = bold),
            h6 = styles.headline2.copy(fontWeight = bold),
            text = body,
            code = mono,
            inlineCode = mono,
            quote = body.copy(fontWeight = FontWeight.Medium),
            paragraph = body,
            ordered = body,
            bullet = body,
            list = body,
            textLink = TextLinkStyles(style = SpanStyle(color = link, textDecoration = TextDecoration.None)),
            table = styles.body2,
            alertTitle = body.copy(fontWeight = bold),
        )
    }
}

private const val DARK_LUMINANCE = 0.5f

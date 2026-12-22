package app.damail.android.feature.reader.html

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Up to here finding the links is a matter of a fraction of a millisecond. */
private const val SHORT_TEXT = 10_000

/**
 * [text] with its http(s) links, which go through the same confirmation as those of HTML mail. Null for the moment this
 * takes with a long text: shown without its links first, it would be laid out twice.
 */
@Composable
internal fun rememberLinkedText(text: String, onLink: (String) -> Unit): AnnotatedString? {
    val color = MiuixTheme.colorScheme.primary
    val currentOnLink by rememberUpdatedState(onLink)
    if (text.length <= SHORT_TEXT) return remember(text, color) { linked(text, color) { currentOnLink(it) } }
    val result by produceState<AnnotatedString?>(null, text, color) {
        value = withContext(Dispatchers.Default) { linked(text, color) { currentOnLink(it) } }
    }
    return result
}

private fun linked(text: String, color: Color, onLink: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    append(text)
    for (range in LinkText.ranges(text)) {
        val url = text.substring(range)
        addLink(
            LinkAnnotation.Clickable(
                tag = url,
                styles = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)),
                linkInteractionListener = { onLink(url) },
            ),
            range.first,
            range.last + 1,
        )
    }
}

/** A plain-text body: selectable, with links ([rememberLinkedText]). */
@Composable
internal fun PlainTextBody(text: AnnotatedString, modifier: Modifier = Modifier) {
    SelectionContainer(modifier) {
        Text(text, fontSize = 17.sp, lineHeight = 24.sp)
    }
}

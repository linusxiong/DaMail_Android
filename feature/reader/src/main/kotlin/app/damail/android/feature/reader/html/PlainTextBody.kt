package app.damail.android.feature.reader.html

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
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

/** A plain-text body: selectable, with http(s) links routed through the same confirmation as HTML mail. */
@Composable
internal fun PlainTextBody(text: String, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    val linkColor = MiuixTheme.colorScheme.primary
    val currentOnLink by rememberUpdatedState(onLink)
    // Building the spans scans the whole text: keep that off the main thread for long mails.
    val annotated by produceState(AnnotatedString(text), text, linkColor) {
        value =
            withContext(Dispatchers.Default) {
                buildAnnotatedString {
                    append(text)
                    for (range in LinkText.ranges(text)) {
                        val url = text.substring(range)
                        addLink(
                            LinkAnnotation.Clickable(
                                tag = url,
                                styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                                linkInteractionListener = { currentOnLink(url) },
                            ),
                            range.first,
                            range.last + 1,
                        )
                    }
                }
            }
    }
    SelectionContainer(modifier) {
        Text(annotated, fontSize = 15.sp, lineHeight = 22.sp)
    }
}

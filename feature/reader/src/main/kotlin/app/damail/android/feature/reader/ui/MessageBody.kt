package app.damail.android.feature.reader.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.trace
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.html.HtmlPreparer
import app.damail.android.feature.reader.html.MailWebView
import app.damail.android.feature.reader.html.PlainTextBody
import app.damail.android.feature.reader.html.ResourcePolicy
import app.damail.android.feature.reader.html.rememberLinkedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Plain text beyond this many characters starts collapsed: laying out megabytes of text would stall the UI. */
private const val PLAIN_TEXT_LIMIT = 100_000

/** From this distance below the window on, in window heights, a message may wait with its WebView. */
private const val AHEAD = 2

/** Above the text; with [PageMargin] on the other sides the same as what an HTML letter brings itself ([HtmlPreparer]). */
private val TextTop = 8.dp

/**
 * The text of one message: HTML in a locked-down WebView that runs from screen edge to screen edge (what margin it gets
 * is the document's own business, see [HtmlPreparer]), plain text as selectable text. [html] and [text] are the original
 * or, when the translation is showing, its translated counterparts.
 *
 * [height] keeps the room of the body while it is loading, [reserve] pixels the first time. [deferrable]: one of several
 * messages, which may be far down the page. [arrived]: the page has stopped moving; creating a WebView and its first
 * frames cost more than a moving page can spare, so that is what they wait for.
 */
@Composable
internal fun MessageBody(
    message: MessageDetail,
    html: String?,
    text: String?,
    imagesAllowed: Boolean,
    onShowImages: () -> Unit,
    onLink: (String) -> Unit,
    height: BodyHeight,
    reserve: Int,
    deferrable: Boolean,
    arrived: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    when {
        !html.isNullOrBlank() -> {
            // Each WebView costs the main thread and memory: messages far below wait until the page gets near them. What
            // has been passed exists already, so nothing above the text being read changes its height.
            var near by remember { mutableStateOf(!deferrable) }
            if (near) {
                HtmlBody(message, html, imagesAllowed, onShowImages, onLink, height, reserve, arrived, modifier)
            } else {
                val window = LocalWindowInfo.current
                Spacer(
                    modifier
                        .fillMaxWidth()
                        .onLayoutRectChanged(0, 0) { if (it.positionInWindow.y < AHEAD * window.containerSize.height) near = true }
                        .holdHeight(height, complete = false, reserve),
                )
            }
        }

        !text.isNullOrBlank() -> {
            var showAll by remember(text) { mutableStateOf(false) }
            val shown = remember(text, showAll) { (if (showAll) text else text.take(PLAIN_TEXT_LIMIT)).trimEnd() }
            val linked = rememberLinkedText(shown, onLink)
            Column(modifier.fillMaxWidth().holdHeight(height, complete = true, reserve)) {
                if (linked != null) {
                    Column(Modifier.padding(horizontal = PageMargin).padding(top = TextTop, bottom = PageMargin)) {
                        PlainTextBody(linked)
                        if (!showAll && text.length > PLAIN_TEXT_LIMIT) {
                            TextLink(stringResource(R.string.reader_show_all), { showAll = true })
                        }
                    }
                }
            }
        }

        else -> Text(
            stringResource(R.string.reader_empty),
            fontSize = 17.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = modifier.padding(horizontal = PageMargin).padding(top = TextTop, bottom = PageMargin),
        )
    }
}

@Composable
private fun HtmlBody(
    message: MessageDetail,
    html: String,
    imagesAllowed: Boolean,
    onShowImages: () -> Unit,
    onLink: (String) -> Unit,
    height: BodyHeight,
    reserve: Int,
    arrived: () -> Boolean,
    modifier: Modifier,
) {
    // Regex work over a possibly large document: off the main thread, redone only when an input changes.
    val prepared by produceState<HtmlPreparer.Prepared?>(null, html, message.id, message.attachments, imagesAllowed) {
        value =
            withContext(Dispatchers.Default) {
                trace("MailBody.prepare") { HtmlPreparer.prepare(html, message.id, message.attachments, imagesAllowed) }
            }
    }
    val ready = prepared
    // Per document: with other images or another language the mail loads again.
    var loaded by remember(ready) { mutableStateOf(false) }
    // Written and read while measuring, the view before the column around it; no state, nothing has to run again for it.
    val view = remember { IntArray(1) }
    Column(modifier.fillMaxWidth().holdHeight(height, complete = loaded, reserve, empty = { view[0] == 0 })) {
        if (ready == null) return@Column
        if (ready.hasRemoteContent && !imagesAllowed) {
            InfoBar(
                text = stringResource(R.string.reader_images_blocked),
                icon = DamailIcons.Image,
                action = stringResource(R.string.reader_show_images),
                onAction = onShowImages,
            )
        }
        if (!arrived()) return@Column
        val policy =
            remember(message.id, ready.inlineImages, imagesAllowed) { ResourcePolicy(message.id, ready.inlineImages.keys, imagesAllowed) }
        MailWebView(
            document = ready.document,
            messageId = message.id,
            policy = policy,
            inlineTypes = ready.inlineImages,
            onLink = onLink,
            onLoaded = { loaded = true },
            modifier =
            Modifier.fillMaxWidth().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                view[0] = placeable.height
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
        )
    }
}

package app.damail.android.feature.reader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.html.HtmlPreparer
import app.damail.android.feature.reader.html.MailWebView
import app.damail.android.feature.reader.html.PlainTextBody
import app.damail.android.feature.reader.html.ResourcePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Plain text beyond this many characters starts collapsed: laying out megabytes of text would stall the UI. */
private const val PLAIN_TEXT_LIMIT = 100_000

/**
 * The text of one message: HTML in a locked-down WebView, plain text as selectable text. [html] and
 * [text] are the original or, when the translation is showing, its translated counterparts.
 */
@Composable
internal fun MessageBody(
    message: MessageDetail,
    html: String?,
    text: String?,
    imagesAllowed: Boolean,
    onShowImages: () -> Unit,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        !html.isNullOrBlank() -> HtmlBody(message, html, imagesAllowed, onShowImages, onLink, modifier)

        !text.isNullOrBlank() -> {
            var showAll by remember(text) { mutableStateOf(false) }
            val shown = if (showAll || text.length <= PLAIN_TEXT_LIMIT) text else text.take(PLAIN_TEXT_LIMIT)
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlainTextBody(shown, onLink)
                if (shown.length < text.length) CompactButton(stringResource(R.string.reader_show_all), { showAll = true })
            }
        }

        else -> Text(stringResource(R.string.reader_empty), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = modifier)
    }
}

@Composable
private fun HtmlBody(
    message: MessageDetail,
    html: String,
    imagesAllowed: Boolean,
    onShowImages: () -> Unit,
    onLink: (String) -> Unit,
    modifier: Modifier,
) {
    // Regex work over a possibly large document: off the main thread, redone only when an input changes.
    val prepared by produceState<HtmlPreparer.Prepared?>(null, html, message.id, message.attachments, imagesAllowed) {
        value = withContext(Dispatchers.Default) { HtmlPreparer.prepare(html, message.id, message.attachments, imagesAllowed) }
    }
    val ready = prepared
    Column(modifier) {
        if (ready == null) {
            // Reserve space so the cards below do not jump while the document is prepared.
            Row(Modifier.fillMaxWidth().heightIn(min = 96.dp)) {}
            return@Column
        }
        if (ready.hasRemoteContent && !imagesAllowed) RemoteImagesBar(onShowImages)
        val policy =
            remember(message.id, ready.inlineImages, imagesAllowed) { ResourcePolicy(message.id, ready.inlineImages.keys, imagesAllowed) }
        MailWebView(
            document = ready.document,
            messageId = message.id,
            policy = policy,
            inlineTypes = ready.inlineImages,
            onLink = onLink,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** "Images blocked" with an eye to show them: the label says what happened, the icon is the action. */
@Composable
private fun RemoteImagesBar(onShow: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            DamailIcons.Image,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            stringResource(R.string.reader_images_blocked),
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.weight(1f),
        )
        ActionIcon(
            DamailIcons.Visibility,
            stringResource(R.string.reader_show_images),
            onShow,
            tint = MiuixTheme.colorScheme.primary,
            size = 36.dp,
            modifier = Modifier.offset(x = 8.dp),
        )
    }
}

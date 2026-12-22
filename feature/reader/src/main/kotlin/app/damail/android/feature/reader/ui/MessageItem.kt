package app.damail.android.feature.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.Priority
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.StatusColors
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.ThreadViewModel
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Things a message needs the screen for: navigation, dialogs and sheets. One instance per screen. */
internal class ScreenActions(
    val openLink: (MessageDetail, String) -> Unit,
    val requestImages: (MessageDetail) -> Unit,
    val editLabels: (MessageDetail) -> Unit,
    val showAddress: (Address) -> Unit,
    /** The panel with everything that can be done with one message. */
    val showPanel: (MessageDetail) -> Unit,
    val copy: (text: String, sensitive: Boolean) -> Unit,
    /** Settings: whether mails show their summary. */
    val showSummaries: (Boolean) -> Unit,
)

/**
 * One message, edge to edge (ADR 0028): sender, subject and labels, the cards that say something about it, body,
 * attachments. In a conversation ([foldable]) a tap on the header folds it to one line; a single message carries the
 * [subject] itself, a conversation shows it once above the first message. Everything it shows is passed in, so an
 * unchanged message skips recomposition while its neighbours change.
 */
@Composable
internal fun MessageItem(
    message: MessageDetail,
    expanded: Boolean,
    foldable: Boolean,
    subject: String?,
    imagesAllowed: Boolean,
    showOriginal: Boolean,
    translating: Boolean,
    summarizing: Boolean,
    showSummary: Boolean,
    downloading: Set<String>,
    vm: ThreadViewModel,
    screen: ScreenActions,
    arrived: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    // Kept while the message is folded, so it opens again at its full height at once.
    val height = rememberSaveable(message.id, saver = BodyHeight.Saver) { BodyHeight() }
    // Opening with the page, the body leaves the rest of the window free: attachments and the next message come up once
    // the text is there, instead of standing under the header for a moment and jumping away.
    val withPage = remember(message.id) { expanded }
    val reserve =
        if (withPage) LocalWindowInfo.current.containerSize.height else with(LocalDensity.current) { UnfoldReserve.roundToPx() }
    Column(modifier.fillMaxWidth()) {
        MessageHeader(message, expanded, foldable, onFold = { vm.toggleExpanded(message.id) }, screen)
        // Height only, no fade: a WebView must not be drawn into a translucent layer (docs/mistakes.md). Around a single
        // message as well: it may get a reply while it is read, and must not load again for that.
        AnimatedVisibility(
            expanded,
            enter = expandVertically(expandFrom = Alignment.Top),
            exit = shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            OpenMessage(
                message = message,
                subject = subject,
                imagesAllowed = imagesAllowed,
                showOriginal = showOriginal,
                translating = translating,
                summarizing = summarizing,
                showSummary = showSummary,
                downloading = downloading,
                vm = vm,
                screen = screen,
                height = height,
                reserve = reserve,
                deferrable = foldable,
                arrived = arrived,
            )
        }
    }
}

/** Room for a body that is unfolded for the first time, until its height is known. */
private val UnfoldReserve = 96.dp

/** Everything below the header of a message that is open. */
@Composable
private fun OpenMessage(
    message: MessageDetail,
    subject: String?,
    imagesAllowed: Boolean,
    showOriginal: Boolean,
    translating: Boolean,
    summarizing: Boolean,
    showSummary: Boolean,
    downloading: Set<String>,
    vm: ThreadViewModel,
    screen: ScreenActions,
    height: BodyHeight,
    reserve: Int,
    deferrable: Boolean,
    arrived: () -> Boolean,
) {
    Column(Modifier.fillMaxWidth()) {
        // The translation currently on screen: null when there is none or the original was asked for.
        val translation = message.translation?.takeIf { !showOriginal }
        // One height for all that stands above the text, so the text glides when the summary arrives or is opened, or a
        // label is added. The space below belongs to it: touch feedback of the last line reaches into it.
        Column(Modifier.fillMaxWidth().animateContentSize().padding(bottom = 12.dp)) {
            if (subject != null) SubjectLine(subject, message.id, Modifier.padding(top = 14.dp))
            MessageTags(
                message,
                onEditLabels = { screen.editLabels(message) },
                Modifier.padding(top = if (subject != null) 10.dp else 12.dp),
            )
            val cards = Modifier.padding(start = PageMargin, end = PageMargin, top = 12.dp)
            message.security?.let { SecurityBanner(it, cards) }
            val summary =
                remember(message.id, vm, screen) {
                    SummaryActions(screen.showSummaries, analyze = { vm.reanalyze(message.id) }, copy = { screen.copy(it, false) })
                }
            MessageSummary(message, showSummary, summarizing, summary, cards)
            message.insight?.let { insight ->
                val copy = remember(screen) { { text: String -> screen.copy(text, true) } }
                Facts(insight.extracted, copy, cards)
            }
        }
        val onLink = remember(message.id, screen) { { url: String -> screen.openLink(message, url) } }
        // The strips stack on each other and on the body, only a hairline of page between them.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (message.truncated) InfoBar(stringResource(R.string.reader_truncated), DamailIcons.Warning, tint = StatusColors.warning)
            if (translating || message.translation != null) {
                TranslationBar(message, translating, showing = translation != null, onToggle = { vm.toggleOriginal(message.id) })
            }
            MessageBody(
                message = message,
                html = if (translation != null) translation.html else message.html,
                text = if (translation != null) translation.body else message.text,
                imagesAllowed = imagesAllowed,
                onShowImages = { screen.requestImages(message) },
                onLink = onLink,
                height = height,
                reserve = reserve,
                deferrable = deferrable,
                arrived = arrived,
            )
        }
        val files = remember(message.attachments) { message.attachments.filter { !it.inline } }
        if (files.isNotEmpty()) {
            val actions =
                remember(message.id, vm) {
                    AttachmentActions(
                        open = { vm.openAttachment(message.id, it) },
                        share = { vm.shareAttachment(message.id, it) },
                        save = { vm.saveAttachment(message.id, it) },
                    )
                }
            AttachmentList(message.id, files, downloading, actions, Modifier.padding(top = 12.dp))
        }
    }
}

/** The subject, in full: it folds only when it is absurdly long, and a tap opens it. */
@Composable
internal fun SubjectLine(subject: String, key: Any, modifier: Modifier = Modifier) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    var cut by remember(key) { mutableStateOf(false) }
    SelectionContainer(modifier.fillMaxWidth()) {
        Text(
            subject.ifBlank { stringResource(R.string.reader_no_subject) },
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            maxLines = if (open) Int.MAX_VALUE else SUBJECT_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut = it.hasVisualOverflow },
            modifier =
            Modifier
                .fillMaxWidth()
                .semantics { heading() }
                .then(if (cut || open) Modifier.clickable { open = !open } else Modifier)
                .padding(horizontal = PageMargin),
        )
    }
}

private const val SUBJECT_LINES = 6

/** Labels and what the analysis found, small and light. A label opens the label sheet; the rest only informs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageTags(message: MessageDetail, onEditLabels: () -> Unit, modifier: Modifier = Modifier) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val insight = message.insight
    val priority = insight?.priority ?: Priority.Normal
    val reply = insight != null && (insight.needsReply || insight.replyDismissed)
    if (message.labels.isEmpty() && insight?.category.isNullOrBlank() && priority == Priority.Normal && !reply) return
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = PageMargin),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        message.labels.forEach { label ->
            Tag(localizedName(label.names, label.name), namedColor(label.color, muted), onClick = onEditLabels)
        }
        if (insight != null) {
            if (insight.category.isNotBlank()) {
                Tag(categoryName(insight.category), namedColor(CATEGORY_COLORS[insight.category], muted))
            }
            when (priority) {
                Priority.High -> Tag(stringResource(R.string.reader_priority_high), MiuixTheme.colorScheme.error)
                Priority.Low -> Tag(stringResource(R.string.reader_priority_low), muted)
                Priority.Normal -> Unit
            }
            if (insight.needsReply) {
                Tag(stringResource(R.string.reader_needs_reply), StatusColors.warning)
            } else if (insight.replyDismissed) {
                Tag(stringResource(R.string.reader_reply_dismissed), muted)
            }
        }
    }
}

/** "Translated to English" with the way back to the original, or the other way round; a spinner while it is made. */
@Composable
private fun TranslationBar(message: MessageDetail, busy: Boolean, showing: Boolean, onToggle: () -> Unit) {
    val translation = message.translation
    val text =
        when {
            busy -> stringResource(R.string.reader_translating)

            showing && translation != null ->
                stringResource(R.string.reader_translated_to, translation.language) +
                    translation.subject.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()

            else -> stringResource(R.string.reader_original)
        }
    InfoBar(
        text = text,
        icon = DamailIcons.Translate,
        busy = busy,
        action =
        if (translation == null || busy) {
            null
        } else {
            stringResource(if (showing) R.string.reader_show_original else R.string.reader_show_translation)
        },
        onAction = onToggle,
    )
}

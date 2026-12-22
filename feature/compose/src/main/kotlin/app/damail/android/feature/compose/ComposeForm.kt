package app.damail.android.feature.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.StatusColors
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import app.damail.android.core.ui.R as CoreR

/**
 * The mail on one page (ADR 0028): title, header lines, body, files, signature, quote. No boxes; the page scrolls under
 * the bar and the toolbar as a whole, and the empty rest of it belongs to the body. While it is not [complete] only the
 * header lines are there: the first frame of a page that opens.
 */
@Composable
internal fun ComposeForm(
    ready: ComposeUiState.Ready,
    vm: ComposeViewModel,
    form: ComposeFormState,
    padding: PaddingValues,
    complete: Boolean,
    takeFocus: Boolean,
    onFocusTaken: () -> Unit,
    onOpenThread: (String) -> Unit,
    onPickFrom: () -> Unit,
    onPickContact: (RecipientField) -> Unit,
) {
    val scroll = rememberScrollState()
    // What went wrong is said at the top; the button that caused it may be far below.
    LaunchedEffect(ready.message) { if (ready.message != null) scroll.animateScrollTo(0) }
    val density = LocalDensity.current
    val top = with(density) { padding.calculateTopPadding().toPx() }
    val bottom = with(density) { padding.calculateBottomPadding().toPx() }
    val intoView = remember(top, bottom) { ClearOfBars(top, bottom) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides intoView) {
        Column(
            Modifier
                .fillMaxSize()
                // A field that got the cursor before [FirstFocus] ran keeps it.
                .onFocusChanged { if (it.hasFocus) onFocusTaken() }
                .imePadding()
                .verticalScroll(scroll)
                .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()),
        ) {
            Title(ready, form.subject)
            Notices(ready, vm)
            if (!ready.editable && ready.send is SendPhase.Idle) StatusRow(ready, onCancel = vm::cancelQueued, onOpenThread = onOpenThread)
            Header(ready, vm, form, onPickFrom, onPickContact)
            if (complete) Content(ready, vm, form)
        }
    }
    if (takeFocus && complete) FirstFocus(ready, form, onFocusTaken)
}

/** Everything below the header lines: the body, files, signature, quote. */
@Composable
private fun ColumnScope.Content(ready: ComposeUiState.Ready, vm: ComposeViewModel, form: ComposeFormState) {
    if (ready.sourceView) {
        SourceBody(form.body, ready.editable)
    } else {
        RichBody(form.body, ready.editable, onFocus = { form.bodyFocused = it })
    }
    Attachments(ready, vm)
    Signature(ready)
    Quote(ready)
    // The scroller passes the height of the page on as a minimum: what is left of it takes taps for the body.
    Spacer(
        Modifier
            .fillMaxWidth()
            .weight(1f)
            .then(
                if (ready.editable) {
                    Modifier.pointerInput(form, ready.sourceView) { detectTapGestures { form.body.focusEnd(ready.sourceView) } }
                } else {
                    Modifier
                },
            ),
    )
}

/** Keeps the line being written clear of the glass above and below: the scroller itself reaches behind both. */
internal class ClearOfBars(private val top: Float, private val bottom: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val above = offset - top
        val below = offset + size - (containerSize - bottom)
        return when {
            above >= 0 && below <= 0 -> 0f

            // Taller than the room between the bars: some of it shows either way, leave it.
            above < 0 && below > 0 -> 0f

            abs(above) < abs(below) -> above

            else -> below
        }
    }
}

/** Puts the cursor where writing begins: the first of recipients, subject and body that is still empty. */
@Composable
private fun FirstFocus(ready: ComposeUiState.Ready, form: ComposeFormState, onTaken: () -> Unit) {
    LaunchedEffect(form) {
        when {
            !ready.editable -> Unit
            ready.to.isEmpty() -> form.input(RecipientField.To).focus.requestFocus()
            ready.initialSubject.isBlank() -> form.subjectFocus.requestFocus()
            else -> form.body.focus.requestFocus()
        }
        onTaken()
    }
}

/** The subject in large type (what kind of mail it is while there is none), and one grey line: state, source, saved or not. */
@Composable
private fun Title(ready: ComposeUiState.Ready, subject: TextFieldState) {
    val typed = subject.text
    Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 4.dp, bottom = 8.dp)) {
        Text(
            if (typed.isBlank()) modeTitle(ready.mode) else typed.toString(),
            // One line is as high as a Chinese one (the taller fallback font), so the page does not move when a Latin subject
            // replaces the title of a new mail.
            modifier = Modifier
                .heightIn(min = with(LocalDensity.current) { 35.sp.toDp() })
                .wrapContentHeight(Alignment.CenterVertically)
                .semantics { heading() },
            fontSize = 24.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val status = statusLabel(ready)
        val source = if (ready.status == DraftStatus.Pending) sourceLabel(ready.source) else ""
        val saved = if (ready.editable) saveLabel(ready.save) else ""
        val line = buildAnnotatedString {
            if (status.first.isNotEmpty()) withStyle(SpanStyle(status.second, fontWeight = FontWeight.Medium)) { append(status.first) }
            listOf(source, saved).filter { it.isNotEmpty() }.forEach {
                if (length > 0) append(" · ")
                append(it)
            }
        }
        // Always there and always as high, so the page does not move when a save starts or ends.
        Text(
            line,
            modifier = Modifier.padding(top = 3.dp).height(with(LocalDensity.current) { 20.sp.toDp() }),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun modeTitle(mode: ComposeMode): String = stringResource(
    when (mode) {
        ComposeMode.New -> R.string.compose_title_new
        ComposeMode.Reply -> R.string.compose_title_reply
        ComposeMode.ReplyAll -> R.string.compose_title_reply_all
        ComposeMode.Forward -> R.string.compose_title_forward
    },
)

/** What a mail that is not a plain draft is waiting for, in the color of that state. */
@Composable
private fun statusLabel(ready: ComposeUiState.Ready): Pair<String, Color> {
    val colors = MiuixTheme.colorScheme
    val scheduled = remember(ready.sendAt) { isScheduled(ready.sendAt) }
    return when (ready.status) {
        DraftStatus.Pending -> stringResource(R.string.compose_status_pending) to StatusColors.warning

        DraftStatus.Rejected -> stringResource(R.string.compose_status_rejected) to colors.error

        DraftStatus.Failed -> stringResource(R.string.compose_status_failed) to colors.error

        DraftStatus.Queued -> stringResource(if (scheduled) R.string.compose_status_scheduled else R.string.compose_status_queued) to
            colors.primary

        DraftStatus.Sending -> stringResource(R.string.compose_status_sending) to colors.primary

        DraftStatus.Sent -> stringResource(R.string.compose_status_sent) to StatusColors.success

        else -> "" to Color.Unspecified
    }
}

@Composable
private fun saveLabel(state: SaveState): String = when (state) {
    // A failure is not a grey aside: it has its own line with a retry.
    SaveState.Idle, is SaveState.Failed -> ""

    SaveState.Saving -> stringResource(R.string.compose_saving)

    SaveState.Saved -> stringResource(R.string.compose_saved)
}

@Composable
private fun Notices(ready: ComposeUiState.Ready, vm: ComposeViewModel) {
    val colors = MiuixTheme.colorScheme
    ready.message?.let { message ->
        Row(
            Modifier.fillMaxWidth().clickable(onClick = vm::dismissMessage).heightIn(min = 48.dp).padding(horizontal = PageMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NoticeText(message.text(), colors.error, Modifier.weight(1f).padding(vertical = 8.dp))
            Icon(
                DamailIcons.Close,
                stringResource(R.string.compose_close),
                Modifier.padding(start = 12.dp).size(18.dp),
                tint = colors.error,
            )
        }
    }
    if (ready.save is SaveState.Failed) {
        Row(Modifier.fillMaxWidth().padding(start = PageMargin, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            NoticeText(stringResource(R.string.compose_save_failed), colors.error, Modifier.weight(1f))
            TextAction(stringResource(CoreR.string.common_retry), vm::retrySave)
        }
    }
    val padded = Modifier.padding(horizontal = PageMargin).padding(bottom = 10.dp)
    if (ready.status == DraftStatus.Pending && !ready.note.isNullOrBlank()) NoticeText(ready.note, colors.onSurfaceVariantSummary, padded)
    // The reason of a failure or a rejection; on a sent mail a warning of the server that sent it.
    if (ready.status in setOf(DraftStatus.Failed, DraftStatus.Rejected, DraftStatus.Sent) && !ready.failure.isNullOrBlank()) {
        NoticeText(ready.failure, colors.error, padded)
    }
}

@Composable
private fun NoticeText(text: String, color: Color, modifier: Modifier) {
    Text(text, modifier = modifier, fontSize = 15.sp, lineHeight = 21.sp, color = color)
}

@Composable
private fun sourceLabel(source: String): String = stringResource(
    when (source) {
        "api" -> R.string.compose_source_api
        "mcp" -> R.string.compose_source_mcp
        "rule" -> R.string.compose_source_rule
        "assistant" -> R.string.compose_source_assistant
        else -> R.string.compose_source_web
    },
)

@Composable
private fun ComposeMessage.text(): String = when (this) {
    ComposeMessage.NeedRecipients -> stringResource(R.string.compose_need_recipients)
    ComposeMessage.EmptyMail -> stringResource(R.string.compose_empty_mail)
    ComposeMessage.DraftChanged -> stringResource(R.string.compose_draft_changed)
    is ComposeMessage.Error -> cause.userMessage()
}

/** To; one line for Cc, Bcc and From that unfolds into three; subject. */
@Composable
private fun Header(
    ready: ComposeUiState.Ready,
    vm: ComposeViewModel,
    form: ComposeFormState,
    onPickFrom: () -> Unit,
    onPickContact: (RecipientField) -> Unit,
) {
    val from = rememberFromOptions(ready)
    val sender = from.firstOrNull { ready.sendsFrom(it) }?.email ?: ready.fromAddress.orEmpty()
    if (!ready.editable) {
        FieldText(stringResource(R.string.compose_to), summary(ready.to))
        FieldText(stringResource(R.string.compose_cc), summary(ready.cc))
        FieldText(stringResource(R.string.compose_bcc), summary(ready.bcc))
        FieldText(stringResource(R.string.compose_from), sender)
        FieldText(stringResource(R.string.compose_subject), form.subject.text.toString())
        return
    }
    var expanded by rememberSaveable { mutableStateOf(ready.cc.isNotEmpty() || ready.bcc.isNotEmpty()) }
    var opened by remember { mutableStateOf(false) }
    val suggest: suspend (String) -> List<Address> = remember(vm) { { q -> vm.contacts(q) } }

    @Composable
    fun recipients(field: RecipientField, label: Int) = RecipientRow(
        label = stringResource(label),
        recipients = ready.recipients(field),
        input = form.input(field),
        onChange = { vm.setRecipients(field, it) },
        suggest = suggest,
        onPickContact = { onPickContact(field) },
    )
    recipients(RecipientField.To, R.string.compose_to)
    if (expanded) {
        recipients(RecipientField.Cc, R.string.compose_cc)
        recipients(RecipientField.Bcc, R.string.compose_bcc)
        val choice = from.size > 1
        FieldRow(stringResource(R.string.compose_from), if (choice) Modifier.clickable(onClick = onPickFrom) else Modifier) {
            SenderText(sender, MiuixTheme.colorScheme.onSurface)
            if (choice) {
                Icon(
                    DamailIcons.ExpandMore,
                    null,
                    Modifier.align(Alignment.CenterVertically).padding(end = 14.dp).size(20.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        }
        LaunchedEffect(opened) { if (opened) form.input(RecipientField.Cc).focus.requestFocus() }
    } else {
        FieldRow(
            stringResource(R.string.compose_cc_bcc_from),
            Modifier.clickable {
                opened = true
                expanded = true
            },
        ) {
            SenderText(sender, MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
    SubjectRow(form)
}

private fun summary(recipients: List<Address>): String = recipients.joinToString(", ") { Recipients.display(it) }

@Composable
private fun RowScope.SenderText(address: String, color: Color) {
    Text(
        address,
        modifier = Modifier.weight(1f).alignByBaseline().padding(vertical = 12.dp).padding(end = PageMargin),
        fontSize = FieldSize,
        lineHeight = FieldLine,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SubjectRow(form: ComposeFormState) {
    val label = stringResource(R.string.compose_subject)
    FieldRow(label, Modifier.pointerInput(form) { detectTapGestures { form.subjectFocus.requestFocus() } }) {
        BasicTextField(
            state = form.subject,
            modifier = Modifier
                .weight(1f)
                .alignByBaseline()
                .padding(top = 12.dp, bottom = 12.dp, end = PageMargin)
                .semantics { contentDescription = label }
                .focusRequester(form.subjectFocus),
            inputTransformation = OneLine,
            textStyle = MiuixTheme.textStyles.main.copy(
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = FieldSize,
                lineHeight = FieldLine,
            ),
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        )
    }
}

/** A long subject wraps, but it stays one line of the mail's header: a typed or pasted line break becomes a space. */
internal object OneLine : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        for (i in length - 1 downTo 0) {
            if (charAt(i) == '\n' || charAt(i) == '\r') replace(i, i + 1, " ")
        }
    }
}

/** What the server appends to the text; edited on the web (ADR 0006), switched off under "More". */
@Composable
private fun Signature(ready: ComposeUiState.Ready) {
    val signature = ready.signature?.takeIf { ready.includeSignature } ?: return
    val text = remember(signature) { HtmlText.toPlain(signature) }
    if (text.isBlank()) return
    Text(
        text,
        modifier = Modifier.padding(horizontal = PageMargin, vertical = 10.dp),
        fontSize = FieldSize,
        lineHeight = FieldLine,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = SIGNATURE_LINES,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The quoted or forwarded mail behind a blue bar; the first lines until it is tapped. */
@Composable
private fun Quote(ready: ComposeUiState.Ready) {
    val quoted = ready.quoteText?.takeIf { it.isNotBlank() && ready.includeQuote } ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    val quote = remember(quoted, open) { if (open) quoted.trim() else quoted.trim().opening(QUOTE_LINES) }
    val bar = MiuixTheme.colorScheme.primary
    val label = stringResource(if (ready.mode == ComposeMode.Forward) R.string.compose_view_forward else R.string.compose_view_quote)
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null, onClickLabel = label) { open = !open }
            .padding(horizontal = PageMargin, vertical = 10.dp)
            .defaultMinSize(minHeight = 48.dp)
            .drawBehind {
                val width = 3.dp.toPx()
                val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - width
                drawRoundRect(bar, Offset(x, 0f), Size(width, size.height), CornerRadius(width / 2))
            }.padding(start = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            quote,
            // A given width: left to choose its own, the text first measures all of itself as one line.
            Modifier.fillMaxWidth(),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = if (open) Int.MAX_VALUE else QUOTE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * What a text cut to [lines] lines can show of itself, and a bit more so that it still ends in an ellipsis. A quoted mail
 * can be hundreds of kilobytes, which must not go to the text layout for eight lines.
 */
internal fun String.opening(lines: Int): String {
    var end = -1
    repeat(lines + 1) {
        end = indexOf('\n', end + 1)
        if (end < 0) return take(OPENING_CHARS)
    }
    return take(minOf(end, OPENING_CHARS))
}

/** More than eight lines of small print on a tablet. */
private const val OPENING_CHARS = 4_000

private const val SIGNATURE_LINES = 6
private const val QUOTE_LINES = 8

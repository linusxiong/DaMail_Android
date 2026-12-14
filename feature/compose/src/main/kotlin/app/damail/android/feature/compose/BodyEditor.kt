package app.damail.android.feature.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.DamailIcons
import com.mohamedrejeb.richeditor.model.RichTextState
import com.mohamedrejeb.richeditor.ui.BasicRichTextEditor
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/**
 * The two ways to write the body (ADR 0010): the rich editor and a plain HTML source field. Both keep their
 * own state; the one that is shown reports its text to the view model after a short pause.
 */
@Stable
internal class BodyEditor(val rich: RichTextState, val source: TextFieldState, private val vm: ComposeViewModel) {
    /** Reports the shown editor's current content to the view model, which saves it when it changed. */
    fun push(sourceView: Boolean) {
        if (sourceView) {
            val text = source.text.toString()
            vm.onBody(HtmlText.toPlain(text), text.takeIf { it.isNotBlank() })
        } else {
            val text = rich.toText()
            vm.onBody(text, if (text.isBlank()) null else rich.toHtml())
        }
    }

    /** Rich to source: shows the editor's HTML so it can be edited by hand. */
    fun toSource() {
        val text = rich.toText()
        source.setTextAndPlaceCursorAtEnd(if (text.isBlank()) "" else HtmlText.pretty(rich.toHtml()))
    }

    /** Source to rich: whatever the rich editor cannot represent is dropped, which is why the user confirms first. */
    fun toRich() {
        rich.setHtml(source.text.toString())
    }
}

@OptIn(FlowPreview::class)
@Composable
internal fun rememberBodyEditor(ready: ComposeUiState.Ready, vm: ComposeViewModel): BodyEditor {
    // The editor's own saver restores what the user had typed after rotation or process death; only a brand new
    // editor is filled from the server's copy.
    var created = false
    val rich = rememberSaveable(saver = RichTextState.Saver) {
        created = true
        RichTextState().also { if (!ready.sourceView) it.setHtml(ready.initialBodyHtml) }
    }
    val source = rememberTextFieldState(if (ready.sourceView) ready.initialBodyHtml else "")
    val editor = remember(rich, source, vm) { BodyEditor(rich, source, vm) }
    val linkColor = MiuixTheme.colorScheme.primary
    SideEffect {
        rich.config.linkColor = linkColor
        rich.config.linkTextDecoration = TextDecoration.Underline
    }
    val firstTime = created
    LaunchedEffect(rich) {
        if (firstTime && !ready.sourceView) {
            val text = rich.toText()
            vm.setBodyBaseline(if (text.isBlank()) null else rich.toHtml())
        }
    }
    val sourceView = rememberUpdatedState(ready.sourceView)
    LaunchedEffect(rich) {
        snapshotFlow { rich.annotatedString }.debounce(BODY_DEBOUNCE_MS).collect { if (!sourceView.value) editor.push(false) }
    }
    LaunchedEffect(source) {
        snapshotFlow { source.text.toString() }.debounce(BODY_DEBOUNCE_MS).collect { if (sourceView.value) editor.push(true) }
    }
    return editor
}

private const val BODY_DEBOUNCE_MS = 300L

@Composable
internal fun RichBody(editor: BodyEditor, editable: Boolean, onFocus: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val onSurface = MiuixTheme.colorScheme.onSurface
    val placeholder = stringResource(R.string.compose_body)
    val rich = editor.rich
    BasicRichTextEditor(
        state = rich,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EDITOR_MIN_HEIGHT)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .onFocusChanged { onFocus(it.isFocused) },
        readOnly = !editable,
        textStyle = MiuixTheme.textStyles.main.copy(color = onSurface),
        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { inner ->
            Box {
                if (editable && rich.annotatedString.text.isEmpty()) {
                    Text(placeholder, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                inner()
            }
        },
    )
}

@Composable
internal fun SourceBody(editor: BodyEditor, editable: Boolean, modifier: Modifier = Modifier) {
    val source = editor.source
    val placeholder = stringResource(R.string.compose_html_placeholder)
    BasicTextField(
        state = source,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EDITOR_MIN_HEIGHT)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        readOnly = !editable,
        textStyle = MiuixTheme.textStyles.main.copy(
            color = MiuixTheme.colorScheme.onSurface,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
        ),
        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        decorator = { inner ->
            Box {
                if (editable && source.text.isEmpty()) Text(placeholder, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                inner()
            }
        },
    )
}

private val EDITOR_MIN_HEIGHT = 200.dp

/** Formatting buttons above the keyboard: bold, italic, underline, strikethrough, lists, link. */
@Composable
internal fun FormatToolbar(rich: RichTextState, onLink: () -> Unit, modifier: Modifier = Modifier) {
    val span = rich.currentSpanStyle
    val decoration = span.textDecoration
    Row(
        modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surfaceContainer).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        ToolButton(DamailIcons.FormatBold, R.string.compose_format_bold, (span.fontWeight?.weight ?: 0) >= FontWeight.SemiBold.weight) {
            rich.toggleSpanStyle(SpanStyle(fontWeight = FontWeight.Bold))
        }
        ToolButton(DamailIcons.FormatItalic, R.string.compose_format_italic, span.fontStyle == FontStyle.Italic) {
            rich.toggleSpanStyle(SpanStyle(fontStyle = FontStyle.Italic))
        }
        ToolButton(
            DamailIcons.FormatUnderlined,
            R.string.compose_format_underline,
            decoration?.contains(TextDecoration.Underline) == true,
        ) {
            rich.toggleSpanStyle(SpanStyle(textDecoration = TextDecoration.Underline))
        }
        ToolButton(
            DamailIcons.FormatStrikethrough,
            R.string.compose_format_strike,
            decoration?.contains(TextDecoration.LineThrough) == true,
        ) {
            rich.toggleSpanStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
        }
        ToolButton(DamailIcons.FormatListBulleted, R.string.compose_format_bullets, rich.isUnorderedList) { rich.toggleUnorderedList() }
        ToolButton(DamailIcons.FormatListNumbered, R.string.compose_format_numbers, rich.isOrderedList) { rich.toggleOrderedList() }
        ToolButton(DamailIcons.Link, R.string.compose_format_link, rich.isLink, onLink)
    }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: Int, active: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        backgroundColor = if (active) MiuixTheme.colorScheme.secondaryContainer else Color.Unspecified,
    ) {
        Icon(icon, stringResource(description))
    }
}

/** Adds, edits or removes a link on the selection. */
@Composable
internal fun LinkDialog(show: Boolean, rich: RichTextState, onDismiss: () -> Unit) {
    var url by rememberSaveable(show) { mutableStateOf(if (show) rich.selectedLinkUrl.orEmpty() else "") }
    var label by rememberSaveable(show) { mutableStateOf("") }
    val editing = show && rich.isLink
    val selecting = show && !rich.selection.collapsed
    OverlayDialog(show = show, title = stringResource(R.string.compose_link_insert), onDismissRequest = onDismiss) {
        TextField(
            value = url,
            onValueChange = { url = it },
            label = stringResource(R.string.compose_link_url),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!editing && !selecting) {
            TextField(
                value = label,
                onValueChange = { label = it },
                label = stringResource(R.string.compose_link_text),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            if (editing) {
                TextButton(
                    text = stringResource(R.string.compose_link_remove),
                    onClick = {
                        rich.removeLink()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
            } else {
                TextButton(text = stringResource(CoreR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(CoreR.string.common_ok),
                enabled = LinkUrls.normalize(url) != null,
                onClick = {
                    val target = LinkUrls.normalize(url)
                    if (target != null) {
                        when {
                            editing -> rich.updateLink(target)
                            selecting -> rich.addLinkToSelection(target)
                            else -> rich.addLink(text = label.ifBlank { url.trim() }, url = target)
                        }
                    }
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

/** Links in a mail are http(s) or mailto only; a bare domain gets https. */
internal object LinkUrls {
    fun normalize(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val lower = text.lowercase()
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:") ->
                text.takeIf { it.substringAfter(':').trimStart('/').isNotEmpty() }

            ':' in text.substringBefore('/') -> null

            Recipients.isValid(text) -> "mailto:$text"

            '.' in text -> "https://$text"

            else -> null
        }
    }
}

package app.damail.android.feature.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The input at the bottom of the chat. It sits in the scaffold's bottom bar and pads itself by the
 * larger of navigation bar and keyboard, so it rides above the keyboard (edge-to-edge, `adjustResize`)
 * and the list above it shrinks accordingly. The text lives here, not in the ViewModel, so typing never
 * recomposes the message list.
 */
@Composable
internal fun ChatInputBar(
    streaming: Boolean,
    enabled: Boolean,
    context: ThreadContext?,
    onSend: (String) -> Boolean,
    onStop: () -> Unit,
    onRemoveContext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable { mutableStateOf("") }
    Column(
        modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        if (context != null) ContextChip(context.subject, onRemoveContext)
        // The button's slot is exactly as tall as a one-line field and shares its bottom edge. One line: the
        // button is centred on the field. More lines: it stays level with the last line, where the text goes.
        val textStyle = MiuixTheme.textStyles.main.copy(lineHeight = INPUT_LINE_HEIGHT)
        val oneLineHeight = TextFieldDefaults.InsideMargin.height * 2 + with(LocalDensity.current) { INPUT_LINE_HEIGHT.toDp() }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                label = stringResource(R.string.assistant_input_hint),
                useLabelAsPlaceholder = true,
                textStyle = textStyle,
                maxLines = MAX_INPUT_LINES,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Box(Modifier.padding(vertical = 4.dp).height(oneLineHeight), contentAlignment = Alignment.Center) {
                if (streaming) {
                    IconButton(onClick = onStop, minHeight = BUTTON_SIZE, minWidth = BUTTON_SIZE) {
                        Icon(
                            DamailIcons.Stop,
                            contentDescription = stringResource(R.string.assistant_stop),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                    }
                } else {
                    val canSend = enabled && text.isNotBlank()
                    IconButton(onClick = {
                        if (onSend(text)) text = ""
                    }, enabled = canSend, minHeight = BUTTON_SIZE, minWidth = BUTTON_SIZE) {
                        Icon(
                            DamailIcons.Send,
                            contentDescription = stringResource(R.string.assistant_send),
                            tint = if (canSend) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
                        )
                    }
                }
            }
        }
    }
}

/** The attached mail thread of the next question, removable. */
@Composable
private fun ContextChip(subject: String?, onRemove: () -> Unit) {
    Row(
        Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(50))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(DamailIcons.Mail, contentDescription = null, Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
        Text(
            subject?.ifBlank { null } ?: if (subject == null) "…" else stringResource(R.string.assistant_no_subject),
            Modifier.weight(1f, fill = false),
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRemove) {
            Icon(DamailIcons.Close, contentDescription = stringResource(R.string.assistant_detach), Modifier.size(18.dp))
        }
    }
}

private const val MAX_INPUT_LINES = 6
private val INPUT_LINE_HEIGHT = 22.sp
private val BUTTON_SIZE = 48.dp

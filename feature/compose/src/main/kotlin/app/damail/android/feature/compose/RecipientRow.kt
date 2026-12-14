package app.damail.android.feature.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.Address
import app.damail.android.core.ui.theme.DamailIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * One recipient line: chips for the addresses so far and a field for the next one. Typing a separator, a
 * paste, the keyboard's action key or leaving the field turns text into chips; text that is not an address
 * stays in the field (in the error color) instead of being lost or poisoning the save.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecipientRow(
    label: String,
    recipients: List<Address>,
    onChange: (List<Address>) -> Unit,
    suggest: suspend (String) -> List<Address>,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    val input = rememberTextFieldState()
    var invalid by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf(emptyList<Address>()) }
    val current by rememberUpdatedState(recipients)
    val change by rememberUpdatedState(onChange)

    // The text this row wrote itself; its echo through the text state is not something the user typed.
    val ownWrite = remember { arrayOfNulls<String>(1) }

    /** Turns what parsed into chips; tokens that are not addresses and the unfinished [rest] stay in the field. */
    fun add(parsed: Recipients.Parsed, rest: String) {
        change(Recipients.merge(current, parsed.addresses))
        val text = (parsed.rejected + rest.trim()).filter { it.isNotEmpty() }.joinToString(", ")
        ownWrite[0] = text.takeIf { it != input.text.toString() }
        input.setTextAndPlaceCursorAtEnd(text)
        invalid = parsed.rejected.isNotEmpty()
    }

    fun commit() {
        val text = input.text.toString()
        if (text.isNotBlank()) add(Recipients.parse(text), "")
    }

    LaunchedEffect(input) {
        var previousLength = 0
        snapshotFlow { input.text.toString() }.collect { next ->
            if (next == ownWrite[0]) {
                ownWrite[0] = null
                previousLength = next.length
                return@collect
            }
            // A jump of more than one character is a paste or a keyboard suggestion; it only becomes chips when
            // it contains addresses, so completing a word while typing does not turn it red.
            val pasted = next.length - previousLength > 1
            val parsed = if (pasted) Recipients.parse(next) else null
            val split = Recipients.split(next)
            when {
                parsed != null && parsed.addresses.isNotEmpty() -> add(parsed, "")
                split != null -> add(Recipients.parse(split.committed), split.rest)
                else -> invalid = false
            }
            previousLength = input.text.length
        }
    }

    LaunchedEffect(focused) {
        snapshotFlow { input.text.toString().trim() }.collectLatest { query ->
            if (!focused || query.isEmpty() || '<' in query || ',' in query) {
                suggestions = emptyList()
                return@collectLatest
            }
            delay(SUGGEST_DELAY_MS)
            suggestions = try {
                suggest(query)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    Column(modifier) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Top) {
            Text(
                label,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 6.dp).widthIn(min = 48.dp),
            )
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                recipients.forEach { address ->
                    RecipientChip(address) { change(current.filterNot { it.address.equals(address.address, ignoreCase = true) }) }
                }
                BasicTextField(
                    state = input,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = MiuixTheme.textStyles.main.copy(
                        color = if (invalid) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                        autoCorrectEnabled = false,
                    ),
                    onKeyboardAction = KeyboardActionHandler { performDefaultAction ->
                        commit()
                        performDefaultAction()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 120.dp)
                        .padding(vertical = 6.dp)
                        .onFocusChanged {
                            focused = it.isFocused
                            if (!it.isFocused) commit()
                        },
                )
            }
            trailing()
        }
        suggestions
            .filter { s -> recipients.none { it.address.equals(s.address, ignoreCase = true) } }
            .take(MAX_SUGGESTIONS)
            .forEach { contact ->
                BasicComponent(
                    title = Recipients.label(contact),
                    summary = contact.address.takeIf { Recipients.label(contact) != it },
                    onClick = {
                        Recipients.fromContact(contact)?.let { change(Recipients.merge(current, listOf(it))) }
                        input.clearText()
                        invalid = false
                        suggestions = emptyList()
                    },
                )
            }
    }
}

@Composable
private fun RecipientChip(address: Address, onRemove: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer)
            .clickable(onClickLabel = stringResource(R.string.compose_remove), onClick = onRemove)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            Recipients.label(address),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MiuixTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.widthIn(max = 220.dp),
        )
        Icon(
            DamailIcons.Close,
            stringResource(R.string.compose_remove),
            Modifier.padding(start = 4.dp).size(16.dp),
            tint = MiuixTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/** Static list of recipients for mails that can no longer be edited. */
@Composable
internal fun RecipientSummary(label: String, recipients: List<Address>) {
    if (recipients.isEmpty()) return
    BasicComponent(title = label, summary = recipients.joinToString(", ") { Recipients.display(it) })
}

private const val SUGGEST_DELAY_MS = 200L
private const val MAX_SUGGESTIONS = 5

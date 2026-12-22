package app.damail.android.feature.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.DamailIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Text of the header fields and the body. */
internal val FieldSize = 16.sp
internal val FieldLine = 24.sp

/**
 * One line of the mail's header: grey label, content, hairline from the page margin to the screen edge. Label and content
 * share a baseline ([alignByBaseline] on the content): Chinese and Latin lines differ in height, so equal paddings do not
 * put them on one line.
 */
@Composable
internal fun FieldRow(label: String, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().rowDivider(start = PageMargin, end = 0.dp).heightIn(min = 48.dp).padding(start = PageMargin),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            modifier = Modifier.padding(top = 12.dp, end = 6.dp).alignByBaseline(),
            fontSize = FieldSize,
            lineHeight = FieldLine,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        content()
    }
}

/** A header line that can no longer be edited. */
@Composable
internal fun FieldText(label: String, text: String) {
    if (text.isBlank()) return
    FieldRow(label) {
        Text(
            text,
            modifier = Modifier.weight(1f).alignByBaseline().padding(vertical = 12.dp).padding(end = PageMargin),
            fontSize = FieldSize,
            lineHeight = FieldLine,
        )
    }
}

/**
 * One recipient line: a chip for every address and a field for the next one ([RecipientInput] turns text into
 * chips). A tap on a chip selects it, a second tap (or backspace in the empty field) removes it, so a tap meant for the
 * field does not delete a recipient.
 */
@Composable
internal fun RecipientRow(
    label: String,
    recipients: List<Address>,
    input: RecipientInput,
    onChange: (List<Address>) -> Unit,
    suggest: suspend (String) -> List<Address>,
    onPickContact: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf(emptyList<Address>()) }
    val current by rememberUpdatedState(recipients)
    val change by rememberUpdatedState(onChange)

    fun remove(address: Address) {
        selected = null
        change(current.filterNot { it.address.equals(address.address, ignoreCase = true) })
    }

    LaunchedEffect(input) {
        snapshotFlow { input.text.text.toString() }.collect { next ->
            if (next.isNotEmpty()) selected = null
            input.onTyped(next, current)?.let(change)
        }
    }

    LaunchedEffect(input, focused) {
        snapshotFlow { input.text.text.toString().trim() }.collectLatest { query ->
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
        FieldRow(label, Modifier.pointerInput(input) { detectTapGestures { input.focus.requestFocus() } }) {
            FlowRow(
                modifier = Modifier.weight(1f).alignByBaseline().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                recipients.forEach { address ->
                    val key = address.address.orEmpty()
                    RecipientChip(
                        address = address,
                        selected = selected == key,
                        onClick = { if (selected == key) remove(address) else selected = key },
                        onRemove = { remove(address) },
                    )
                }
                // As high as a chip, so the line does not move when the first one arrives.
                Box(Modifier.weight(1f).widthIn(min = 80.dp).heightIn(min = ChipHeight), contentAlignment = Alignment.CenterStart) {
                    BasicTextField(
                        state = input.text,
                        inputTransformation = input.watch,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = MiuixTheme.textStyles.main.copy(
                            color = if (input.invalid) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                            fontSize = FieldSize,
                            lineHeight = FieldLine,
                        ),
                        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                            autoCorrectEnabled = false,
                        ),
                        onKeyboardAction = KeyboardActionHandler { performDefaultAction ->
                            input.commit(current)?.let(change)
                            performDefaultAction()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = label }
                            .focusRequester(input.focus)
                            .onPreviewKeyEvent { event ->
                                val last = current.lastOrNull()
                                if (event.key != Key.Backspace || event.type != KeyEventType.KeyDown || input.text.text.isNotEmpty() ||
                                    last == null
                                ) {
                                    false
                                } else {
                                    if (selected == last.address) remove(last) else selected = last.address
                                    true
                                }
                            }.onFocusChanged {
                                focused = it.isFocused
                                if (!it.isFocused) {
                                    selected = null
                                    input.commit(current)?.let(change)
                                }
                            },
                    )
                }
            }
            // The slot stays when the button goes, so the chips do not reflow when the focus moves.
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (focused) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onPickContact),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            DamailIcons.AddCircleFilled,
                            stringResource(R.string.compose_add_contact),
                            Modifier.size(26.dp),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        suggestions
            .filter { s -> recipients.none { it.address.equals(s.address, ignoreCase = true) } }
            .take(MAX_SUGGESTIONS)
            .forEach { contact ->
                ContactLine(
                    contact,
                    onClick = {
                        Recipients.fromContact(contact)?.let { change(Recipients.merge(current, listOf(it))) }
                        input.clear()
                        suggestions = emptyList()
                    },
                )
            }
    }
}

@Composable
private fun RecipientChip(address: Address, selected: Boolean, onClick: () -> Unit, onRemove: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val remove = stringResource(R.string.compose_remove)
    val content = if (selected) colors.onPrimary else colors.primary
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (selected) colors.primary else colors.primary.copy(alpha = CHIP_ALPHA))
            .clickable(onClickLabel = remove.takeIf { selected }, onClick = onClick)
            .semantics {
                this.selected = selected
                customActions = listOf(
                    CustomAccessibilityAction(remove) {
                        onRemove()
                        true
                    },
                )
            }.heightIn(min = ChipHeight)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            Recipients.label(address),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = FieldSize,
            lineHeight = FieldLine,
            color = content,
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 240.dp),
        )
        if (selected) Icon(DamailIcons.Close, null, Modifier.size(16.dp), tint = content)
    }
}

/** A contact edge to edge: avatar, name, address. */
@Composable
internal fun ContactLine(contact: Address, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val name = Recipients.label(contact)
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .rowDivider(start = PageMargin + AvatarSize + AvatarGap, end = 0.dp)
            .heightIn(min = 56.dp)
            .padding(horizontal = PageMargin, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AvatarGap),
    ) {
        SenderAvatar(name, contact.address, size = AvatarSize)
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = FieldSize, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (name != contact.address) {
                Text(
                    contact.address.orEmpty(),
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

private val ChipHeight = 32.dp
private val AvatarSize = 36.dp
private val AvatarGap = 12.dp
private const val CHIP_ALPHA = 0.13f
private const val SUGGEST_DELAY_MS = 200L
private const val MAX_SUGGESTIONS = 5

package app.damail.android.feature.assistant

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.PageToolbarDefaults
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassGroup
import app.damail.android.core.ui.component.glass.GlassGroupIcon
import app.damail.android.core.ui.component.glass.glass
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalPageColor
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The input floating over the chat: a glass capsule with the metrics of the lists' bottom toolbar and the send button
 * inside. The messages scroll behind it and fade out. It sits in the scaffold's bottom bar and pads itself by the
 * larger of navigation bar and keyboard, so it rides above the keyboard (edge-to-edge, `adjustResize`) and the list
 * above it shrinks accordingly. The text lives here, not in the ViewModel, so typing never recomposes the messages.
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
    val input = rememberTextFieldState()
    val hasText by remember(input) { derivedStateOf { input.text.isNotBlank() } }
    // The button's slot is exactly as tall as a one-line field and shares its bottom edge. One line: the button is
    // centred on the field. More lines: it stays level with the last line, where the text goes.
    val oneLine = maxOf(GlassDefaults.ToolbarButton, FIELD_PADDING * 2 + with(LocalDensity.current) { LINE_HEIGHT.toDp() })
    Column(
        modifier
            .fillMaxWidth()
            .fadeBehind(LocalPageColor.current)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = PageToolbarDefaults.SideMargin)
            .padding(top = PageToolbarDefaults.ContentGap, bottom = PageToolbarDefaults.BottomGap),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (context != null) ContextChip(context.subject, onRemoveContext)
        Row(Modifier.fillMaxWidth().glass(shape = FieldShape), verticalAlignment = Alignment.Bottom) {
            InputField(input, Modifier.weight(1f).heightIn(min = oneLine))
            Box(Modifier.height(oneLine).width(GlassDefaults.ToolbarButton), contentAlignment = Alignment.Center) {
                if (streaming) {
                    RoundButton(DamailIcons.StopFilled, 24.dp, stringResource(R.string.assistant_stop), enabled = true, onClick = onStop)
                } else {
                    RoundButton(
                        DamailIcons.ArrowUp,
                        22.dp,
                        stringResource(R.string.assistant_send),
                        enabled = enabled && hasText,
                        onClick = { if (onSend(input.text.toString())) input.clearText() },
                    )
                }
            }
        }
    }
}

@Composable
private fun InputField(input: TextFieldState, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    val style = MiuixTheme.textStyles.main.copy(fontSize = 17.sp, lineHeight = LINE_HEIGHT, color = colors.onSurface)
    val hint = stringResource(R.string.assistant_input_hint)
    BasicTextField(
        state = input,
        modifier = modifier,
        textStyle = style,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = MAX_INPUT_LINES),
        cursorBrush = SolidColor(colors.primary),
        decorator = { field ->
            Box(
                Modifier.padding(start = 18.dp, end = 4.dp, top = FIELD_PADDING, bottom = FIELD_PADDING),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (input.text.isEmpty()) {
                    Text(hint, style = style, color = colors.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                field()
            }
        },
    )
}

/** Send and stop: a filled circle inside the capsule. The target is the whole end of the capsule. */
@Composable
private fun RoundButton(icon: ImageVector, iconSize: Dp, description: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(GlassDefaults.ToolbarButton)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(CIRCLE)
                .clip(CircleShape)
                .background(if (enabled) colors.primary else colors.onSurface.copy(alpha = DISABLED_FILL))
                .indication(source, LocalIndication.current),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = description,
                Modifier.size(iconSize),
                tint = if (enabled) colors.onPrimary else colors.onSurface.copy(alpha = DISABLED_ICON),
            )
        }
    }
}

/** The attached mail thread of the next question, removable. */
@Composable
private fun ContextChip(subject: String?, onRemove: () -> Unit) {
    GlassGroup {
        Icon(
            DamailIcons.Mail,
            contentDescription = null,
            Modifier.padding(start = 12.dp, end = 8.dp).size(20.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
        Text(
            subject?.ifBlank { null } ?: if (subject == null) "…" else stringResource(R.string.assistant_no_subject),
            Modifier.weight(1f, fill = false),
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        GlassGroupIcon(DamailIcons.Close, stringResource(R.string.assistant_detach), onClick = onRemove)
    }
}

/**
 * The page color rising behind the bar, as under the lists' bottom toolbar: text dissolves before it reaches the screen
 * edge. The fade ends at the top of the keyboard, not at the bottom of the window. The keyboard's height is read while
 * drawing.
 */
@Composable
private fun Modifier.fadeBehind(page: Color): Modifier {
    val ime = WindowInsets.ime
    return drawWithCache {
        val fade =
            Brush.verticalGradient(
                0f to page.copy(alpha = 0f),
                0.55f to page.copy(alpha = 0.7f),
                1f to page.copy(alpha = 0.96f),
                endY = (size.height - ime.getBottom(this)).coerceAtLeast(1f),
            )
        onDrawBehind { drawRect(fade) }
    }
}

/** Round ends while the field has one line, 24 dp corners once it grows. */
private val FieldShape: () -> Shape = { RoundedCornerShape(FIELD_CORNER) }

private const val MAX_INPUT_LINES = 6
private val LINE_HEIGHT = 22.sp
private val FIELD_PADDING: Dp = 13.dp
private val FIELD_CORNER = 24.dp
private val CIRCLE = 36.dp
private const val DISABLED_FILL = 0.1f
private const val DISABLED_ICON = 0.35f

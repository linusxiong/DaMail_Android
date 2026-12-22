package app.damail.android.feature.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassGroup
import app.damail.android.core.ui.component.glass.GlassGroupIcon
import app.damail.android.core.ui.theme.DamailIcons
import com.mohamedrejeb.richeditor.model.RichTextState
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The page's bottom toolbar sits over the navigation bar; the rest of the keyboard's height is added here. */
@Composable
internal fun Modifier.followKeyboard(): Modifier = windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))

/** Glass capsule at the end of the line above the keyboard: format and attach. "Aa" unfolds the format buttons beside it. */
@Composable
internal fun ComposeToolbar(ready: ComposeUiState.Ready, form: ComposeFormState, onAttach: () -> Unit, modifier: Modifier = Modifier) {
    val formatting = form.formatOpen && form.bodyFocused && !ready.sourceView
    Row(
        modifier.fillMaxWidth().followKeyboard(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = formatting,
            modifier = Modifier.weight(1f, fill = false),
            enter = fadeIn() + scaleIn(initialScale = 0.6f, transformOrigin = TransformOrigin(1f, 0.5f)),
            exit = fadeOut() + scaleOut(targetScale = 0.6f, transformOrigin = TransformOrigin(1f, 0.5f)),
        ) {
            FormatBar(form.body.rich, onLink = { form.showLink = true }, Modifier.padding(end = 10.dp))
        }
        GlassGroup(height = GlassDefaults.ToolbarButton) {
            // The source view has no formatting to toggle: it is typed as tags.
            if (!ready.sourceView) {
                ToolButton(DamailIcons.TextFormat, R.string.compose_format, active = formatting) {
                    if (formatting) {
                        form.formatOpen = false
                    } else {
                        if (!form.bodyFocused) form.body.focus.requestFocus()
                        form.formatOpen = true
                    }
                }
            }
            GlassGroupIcon(DamailIcons.Attach, stringResource(R.string.compose_attach), onClick = onAttach)
        }
    }
}

/** Bold, italic, underline, strikethrough, lists and link; scrolls sideways when it does not fit. */
@Composable
internal fun FormatBar(rich: RichTextState, onLink: () -> Unit, modifier: Modifier = Modifier) {
    val span = rich.currentSpanStyle
    val decoration = span.textDecoration
    GlassGroup(modifier, height = GlassDefaults.ToolbarButton) {
        Row(Modifier.clip(CircleShape).horizontalScroll(rememberScrollState())) {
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
            ToolButton(DamailIcons.FormatListBulleted, R.string.compose_format_bullets, rich.isUnorderedList) {
                rich.toggleUnorderedList()
            }
            ToolButton(DamailIcons.FormatListNumbered, R.string.compose_format_numbers, rich.isOrderedList) { rich.toggleOrderedList() }
            ToolButton(DamailIcons.Link, R.string.compose_format_link, rich.isLink, onLink)
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, description: Int, active: Boolean, onClick: () -> Unit) {
    val primary = MiuixTheme.colorScheme.primary
    GlassGroupIcon(
        icon,
        stringResource(description),
        onClick,
        modifier = Modifier
            .semantics { selected = active }
            .then(if (active) Modifier.background(primary.copy(alpha = 0.14f), CircleShape) else Modifier),
        tint = if (active) primary else Color.Unspecified,
    )
}

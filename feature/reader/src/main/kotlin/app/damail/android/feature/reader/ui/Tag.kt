package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextButtonColors
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Small colored label (category, priority, mail label). Clickable when [onClick] is given. */
@Composable
internal fun Tag(text: String, color: Color, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: (() -> Unit)? = null) {
    val clickable = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Row(
        modifier
            .defaultMinSize(minHeight = 24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .then(clickable)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp).padding(end = 2.dp), tint = color)
        Text(text, color = color, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A text button sized for inline use next to tags and in cards: 13 sp, 32 dp high (the default button text is 17 sp). */
@Composable
internal fun CompactButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: TextButtonColors = ButtonDefaults.textButtonColors(),
) {
    TextButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = 10.dp,
        minWidth = 0.dp,
        minHeight = 32.dp,
        colors = colors,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        textStyle = MiuixTheme.textStyles.button.copy(fontSize = 13.sp),
    )
}

/**
 * A single-glyph action (translate, re-analyze, unsubscribe…): a [size] hit target with a [glyph]-sized icon and no
 * fill, so a row of them stays light. [description] is what a screen reader says; [busy] swaps the icon for a spinner.
 */
@Composable
internal fun ActionIcon(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    tint: Color = MiuixTheme.colorScheme.onSurfaceVariantActions,
    size: Dp = ActionIconSize,
    glyph: Dp = ActionGlyphSize,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = description },
        enabled = enabled && !busy,
        minWidth = size,
        minHeight = size,
    ) {
        if (busy) {
            InfiniteProgressIndicator(size = glyph - 2.dp, color = MiuixTheme.colorScheme.primary)
        } else {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) tint else tint.copy(alpha = DISABLED_ALPHA),
                modifier = Modifier.size(glyph),
            )
        }
    }
}

internal val ActionIconSize = 40.dp
internal val ActionGlyphSize = 20.dp
private const val DISABLED_ALPHA = 0.38f

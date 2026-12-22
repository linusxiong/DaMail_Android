package app.damail.android.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.PageMargin
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The grey of cards, bars and the bands between messages on this white page. `surface` is that grey in the light theme,
 * but the page color itself in the dark one (black), where the card color takes over.
 */
@Composable
@ReadOnlyComposable
internal fun softFill(): Color {
    val colors = MiuixTheme.colorScheme
    return if (colors.surface != colors.background) colors.surface else colors.surfaceContainer
}

/** One quiet line about the message across the page: what happened on the left, what to do about it on the right. */
@Composable
internal fun InfoBar(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    busy: Boolean = false,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().background(softFill()).heightIn(min = 48.dp).padding(start = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (busy) {
            InfiniteProgressIndicator(size = 18.dp, color = tint)
        } else {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Text(
            text,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            color = tint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 6.dp),
        )
        if (action == null) {
            Box(Modifier.size(6.dp))
        } else {
            Box(
                Modifier.clickable(role = Role.Button, onClick = onAction).heightIn(min = 48.dp).padding(horizontal = PageMargin),
                contentAlignment = Alignment.Center,
            ) {
                Text(action, fontSize = 15.sp, lineHeight = 20.sp, color = MiuixTheme.colorScheme.primary, maxLines = 1)
            }
        }
    }
}

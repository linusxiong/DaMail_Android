package app.damail.android.feature.mail.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.LocalDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val TouchHeight = 48.dp

/** Above and below the track, inside the touch area. */
private val TrackInset = 6.dp
private val ThumbInset = 2.dp

/** The iOS segmented control: a grey track with a raised thumb that springs to the chosen segment (read in draw only). */
@Composable
internal fun ScopeSwitch(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val track = colors.secondaryContainer
    val thumb = if (LocalDarkTheme.current) colors.secondary else colors.surfaceContainer
    val position = animateFloatAsState(selected.toFloat(), spring(dampingRatio = 0.82f, stiffness = 420f), label = "scope")
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind {
                val inset = TrackInset.toPx()
                val trackHeight = size.height - inset * 2
                drawRoundRect(track, Offset(0f, inset), Size(size.width, trackHeight), CornerRadius(trackHeight / 2))
                val gap = ThumbInset.toPx()
                val segment = (size.width - gap * 2) / options.size
                val index = if (layoutDirection == LayoutDirection.Ltr) position.value else options.size - 1 - position.value
                val thumbHeight = trackHeight - gap * 2
                drawRoundRect(thumb, Offset(gap + segment * index, inset + gap), Size(segment, thumbHeight), CornerRadius(thumbHeight / 2))
            }.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, text ->
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = TouchHeight)
                    .selectable(index == selected, interactionSource = null, indication = null, role = Role.Tab) { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text,
                    modifier = Modifier.padding(horizontal = 12.dp),
                    fontSize = 14.sp,
                    fontWeight = if (index == selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

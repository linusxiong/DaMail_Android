package app.damail.android.feature.home.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.LocalDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Touch height; the drawn track is [TrackInset] smaller at the top and the bottom. */
private val ControlHeight = 48.dp
private val TrackInset = 5.dp
private val ThumbInset = 3.dp
private val ThumbDark = Color(0xFF636366)

/**
 * The iOS segmented control: a grey capsule with a raised thumb that springs to the chosen segment. The thumb position is
 * read while drawing only, so the slide never recomposes the labels.
 */
@Composable
internal fun SegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val dark = LocalDarkTheme.current
    val colors = MiuixTheme.colorScheme
    val track = colors.onSurface.copy(alpha = if (dark) 0.14f else 0.07f)
    val thumb = if (dark) ThumbDark else Color.White
    val position = animateFloatAsState(selected.toFloat(), spring(dampingRatio = 0.8f, stiffness = 420f), label = "segment")
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind {
                val inset = TrackInset.toPx()
                val trackHeight = size.height - inset * 2
                drawRoundRect(track, Offset(0f, inset), Size(size.width, trackHeight), CornerRadius(trackHeight / 2))
                val gap = ThumbInset.toPx()
                val segment = (size.width - gap * 2) / options.size
                val index = position.value.coerceIn(0f, options.size - 1f)
                val slot = if (layoutDirection == LayoutDirection.Ltr) index else options.size - 1 - index
                val thumbHeight = trackHeight - gap * 2
                drawRoundRect(
                    thumb,
                    Offset(gap + slot * segment, inset + gap),
                    Size(segment, thumbHeight),
                    CornerRadius(thumbHeight / 2),
                )
            }.padding(horizontal = ThumbInset)
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = ControlHeight)
                    .selectable(
                        selected = index == selected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    ).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 15.sp,
                    fontWeight = if (index == selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

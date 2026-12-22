package app.damail.android.core.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One choice of a card of choices: a blue check at the end of the selected row, nothing on the others. */
@Composable
fun GroupCheckRow(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, divider: Boolean = true) {
    GroupRow(
        title = title,
        modifier = modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        divider = divider,
        trailing = {
            if (selected) {
                Icon(
                    DamailIcons.Check,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 12.dp).size(24.dp),
                    tint = MiuixTheme.colorScheme.primary,
                )
            }
        },
    )
}

/** A row that is a button: a centered label and nothing else ("Sign out"). [color] is the primary color by default. */
@Composable
fun GroupButtonRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    enabled: Boolean = true,
    divider: Boolean = false,
) {
    Box(
        modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .rowDivider(divider)
            .heightIn(min = GroupDefaults.RowHeight)
            .padding(horizontal = GroupDefaults.Inset, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            modifier = Modifier.alpha(if (enabled) 1f else 0.4f),
            fontSize = 17.sp,
            lineHeight = 22.sp,
            color = color.takeOrElse { MiuixTheme.colorScheme.primary },
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The round check of iOS: a filled circle with a tick, or an empty ring. Only the picture; what is around it says (and
 * does) the rest. [color] is the primary color by default; the tick is white, or what goes on the primary color.
 */
@Composable
fun RoundCheck(checked: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp, color: Color = Color.Unspecified) {
    val colors = MiuixTheme.colorScheme
    val tick = if (color.isSpecified) Color.White else colors.onPrimary
    Icon(
        if (checked) DamailIcons.CheckCircleFilled else DamailIcons.Circle,
        contentDescription = null,
        // The tick is a hole in the symbol: a disc behind it gives it a color of its own.
        modifier = modifier.size(size).drawBehind { if (checked) drawCircle(tick, this.size.minDimension * 0.32f) },
        tint = if (checked) color.takeOrElse { colors.primary } else colors.onSurfaceVariantActions.copy(alpha = 0.6f),
    )
}

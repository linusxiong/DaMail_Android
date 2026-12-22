package app.damail.android.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalGroupColor
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Metrics of the grouped (iOS "inset grouped") lists. */
object GroupDefaults {
    val Corner = 24.dp
    val RowHeight = 52.dp

    /** Start and end padding inside a card. */
    val Inset = 18.dp

    /** Width of the icon column, so titles and dividers line up in every card. */
    val IconColumn = 30.dp
    val IconGap = 14.dp

    /** Between two cards. */
    val Gap = 20.dp

    /** Where a divider under a row with an icon starts: at the title. */
    val IconDividerInset = Inset + IconColumn + IconGap
}

/** Card color of the current surface (page or sheet). */
@Composable
fun groupColor(): Color = LocalGroupColor.current.takeOrElse { MiuixTheme.colorScheme.surfaceContainer }

/** Shape of one item of a card whose rows are separate lazy list items. */
fun groupItemShape(first: Boolean, last: Boolean): Shape = RoundedCornerShape(
    topStart = if (first) GroupDefaults.Corner else 0.dp,
    topEnd = if (first) GroupDefaults.Corner else 0.dp,
    bottomStart = if (last) GroupDefaults.Corner else 0.dp,
    bottomEnd = if (last) GroupDefaults.Corner else 0.dp,
)

/** A rounded card with the page margin at its sides. */
@Composable
fun GroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GroupItem(first = true, last = true, modifier = modifier, content = content)
}

/** One slice of a card, for lazy lists: every row is its own item and only the outer ones are rounded. */
@Composable
fun GroupItem(first: Boolean, last: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = PageMargin)
            .clip(groupItemShape(first, last))
            .background(groupColor()),
        content = content,
    )
}

/**
 * Title above a card. [badge] sits right after the title (a warning mark); [trailing] holds a small control at the end
 * (a chevron that folds the section, a clear button).
 */
@Composable
fun GroupHeader(
    text: String,
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(
                start = PageMargin + GroupDefaults.Inset,
                end = PageMargin + GroupDefaults.Inset,
                top = GroupDefaults.Gap + 4.dp,
                bottom = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            badge?.invoke()
        }
        trailing?.invoke()
    }
}

/** Hairline at the bottom of a row, from [start] to the end inset. Drawn, not laid out. */
@Composable
fun Modifier.rowDivider(visible: Boolean = true, start: Dp = GroupDefaults.Inset, end: Dp = GroupDefaults.Inset): Modifier {
    if (!visible) return this
    val color = MiuixTheme.colorScheme.dividerLine
    return drawBehind {
        val y = size.height - 0.5.dp.toPx() / 2
        val ltr = layoutDirection == LayoutDirection.Ltr
        val from = (if (ltr) start else end).toPx()
        val to = size.width - (if (ltr) end else start).toPx()
        drawLine(color, Offset(from, y), Offset(to, y), strokeWidth = 0.5.dp.toPx())
    }
}

/**
 * One row of a card: icon, title (with an optional second line), value on the right, chevron.
 *
 * [icon] is drawn in [iconTint] (primary by default, as in Mail's mailbox list); with [iconBackground] it becomes a white
 * glyph on a small colored tile (as in Settings). [divider]: the hairline below; pass false for the last row of a card.
 */
@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    iconBackground: Color = Color.Unspecified,
    leading: (@Composable () -> Unit)? = null,
    titleColor: Color = Color.Unspecified,
    titleWeight: FontWeight = FontWeight.Normal,
    summary: String? = null,
    summaryMaxLines: Int = 2,
    value: String? = null,
    valueColor: Color = Color.Unspecified,
    chevron: Boolean = false,
    enabled: Boolean = true,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val hasLeading = icon != null || leading != null
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .rowDivider(divider, start = if (hasLeading) GroupDefaults.IconDividerInset else GroupDefaults.Inset)
            .heightIn(min = GroupDefaults.RowHeight)
            .padding(horizontal = GroupDefaults.Inset, vertical = 8.dp)
            .alpha(if (enabled) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasLeading) {
            Box(Modifier.size(GroupDefaults.IconColumn), contentAlignment = Alignment.Center) {
                if (leading != null) {
                    leading()
                } else if (icon != null) {
                    RowIcon(icon, iconTint, iconBackground)
                }
            }
            Box(Modifier.size(GroupDefaults.IconGap))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = titleWeight,
                color = titleColor.takeOrElse { colors.onSurface },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrEmpty()) {
                Text(
                    summary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = summaryMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!value.isNullOrEmpty()) {
            Text(
                value,
                modifier = Modifier.padding(start = 12.dp),
                fontSize = 17.sp,
                lineHeight = 22.sp,
                color = valueColor.takeOrElse { colors.onSurfaceVariantSummary },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke(this)
        if (chevron) RowChevron(Modifier.padding(start = 6.dp))
    }
}

/** The grey chevron of a row that opens another page. */
@Composable
fun RowChevron(modifier: Modifier = Modifier) {
    Icon(
        DamailIcons.ChevronRight,
        contentDescription = null,
        modifier = modifier.size(20.dp),
        tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.65f),
    )
}

@Composable
private fun RowIcon(icon: ImageVector, tint: Color, background: Color) {
    if (background == Color.Unspecified) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp), tint = tint.takeOrElse { MiuixTheme.colorScheme.primary })
    } else {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(background), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint.takeOrElse { Color.White })
        }
    }
}

/** A row with a green switch; the whole row toggles. */
@Composable
fun GroupSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconBackground: Color = Color.Unspecified,
    summary: String? = null,
    enabled: Boolean = true,
    divider: Boolean = true,
) {
    GroupRow(
        title = title,
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        icon = icon,
        iconBackground = iconBackground,
        summary = summary,
        enabled = enabled,
        divider = divider,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.padding(start = 12.dp),
                colors = SwitchDefaults.switchColors(checkedTrackColor = AppleColors.Green),
                enabled = enabled,
            )
        },
    )
}

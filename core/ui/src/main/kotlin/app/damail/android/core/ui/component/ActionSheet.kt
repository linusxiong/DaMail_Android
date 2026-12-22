package app.damail.android.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.R
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One of the big squares of an [ActionSheet]. [danger]: drawn in the error color (delete). */
class ActionTile(val icon: ImageVector, val label: String, val danger: Boolean = false, val onClick: () -> Unit)

/**
 * What can be done with one mail, as in Apple's Mail: who and what it is about with a round close button, the main
 * actions as a row of equal squares, and everything else in grouped rows below ([content]: `GroupCard`s, each with its
 * own space above). A tile closes the sheet before it acts; rows do that themselves.
 */
@Composable
fun ActionSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    avatar: @Composable () -> Unit,
    title: String,
    subtitle: String,
    tiles: List<ActionTile>,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            SheetHeader(avatar, title, subtitle, onDismiss)
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    tiles.forEach { tile -> Tile(tile, onDismiss, Modifier.weight(1f)) }
                }
                content()
            }
        }
    }
}

/** Avatar, two lines of text and the round close button at the top of a sheet about one or more mails. */
@Composable
fun SheetHeader(avatar: @Composable () -> Unit, title: String, subtitle: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalAlignment = Alignment.CenterVertically) {
        avatar()
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                title,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 48 dp to touch around a 40 dp circle, whose edge stays on the page margin.
        Box(
            Modifier.padding(start = 4.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(Modifier.size(40.dp).background(groupColor(), CircleShape), contentAlignment = Alignment.Center) {
                Icon(
                    DamailIcons.Close,
                    contentDescription = stringResource(R.string.common_close),
                    modifier = Modifier.size(24.dp),
                    tint = colors.onSurface,
                )
            }
        }
    }
}

@Composable
private fun Tile(tile: ActionTile, onDismiss: () -> Unit, modifier: Modifier) {
    val color = if (tile.danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface
    Column(
        modifier
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(groupColor())
            .clickable(role = Role.Button) {
                onDismiss()
                tile.onClick()
            }.padding(horizontal = 4.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(tile.icon, contentDescription = null, modifier = Modifier.size(26.dp), tint = color)
        Text(tile.label, fontSize = 13.sp, lineHeight = 17.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

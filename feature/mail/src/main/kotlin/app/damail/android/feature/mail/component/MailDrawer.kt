package app.damail.android.feature.mail.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.search.SearchLang
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Gap kept free on the end side of a row, so the highlight is a pill that does not touch the panel edge. */
private val RowEndGap = 12.dp
private val RowPill = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
private const val SELECTED_ALPHA = 0.14f

/** Width of the slot at the end of mailbox and folder rows: the chevron, or nothing, so the counters line up. */
private val ToggleSlot = 40.dp

/** A selection further down than this many entries scrolls into view when the drawer opens. */
private const val SCROLL_TO_SELECTION_FROM = 8

/**
 * Gmail-style navigation drawer for the mail tab: what the list shows is picked here, not in a bar menu.
 * Views, AI categories, pinned labels and each mailbox with its folders, counters on the right (unread
 * ones bold), the current list as a primary-tinted pill. Choosing a row applies it and closes the drawer.
 */
@Composable
internal fun MailDrawer(
    show: Boolean,
    nav: MailNav,
    current: MailFilter,
    lang: SearchLang,
    onPick: (MailFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    NavDrawer(show = show, onDismissRequest = onDismiss) {
        DrawerContent(nav, current, lang, onPick)
    }
}

@Composable
private fun DrawerContent(nav: MailNav, current: MailFilter, lang: SearchLang, onPick: (MailFilter) -> Unit) {
    val resources = LocalResources.current
    // The mailbox the list is in starts expanded; the chevrons toggle the rest.
    var expanded by remember { mutableStateOf(scopedAccountId(current, nav)?.let { setOf(it) } ?: emptySet()) }
    val onToggle = remember { { id: Long -> expanded = if (id in expanded) expanded - id else expanded + id } }
    val entries = remember(nav, current, lang, resources, expanded) { drawerEntries(nav, current, lang, resources, expanded) }

    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val startInset = insets.calculateStartPadding(LocalLayoutDirection.current)
    val selectedIndex = entries.indexOfFirst { it is DrawerEntry.Item && it.selected }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (selectedIndex > SCROLL_TO_SELECTION_FROM) selectedIndex - 3 else 0,
    )
    val topInset = insets.calculateTopPadding()
    val bottomInset = insets.calculateBottomPadding()
    Box(Modifier.fillMaxSize()) {
        // Edge to edge: the list scrolls under the system bars, so rows would run through the clock and the
        // gesture pill. A short fade of the panel color keeps them readable.
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = topInset + 8.dp, bottom = bottomInset + 8.dp),
        ) {
            items(entries, key = { it.key }, contentType = { it.type }) { entry ->
                when (entry) {
                    DrawerEntry.Header -> DrawerHeader(startInset)
                    is DrawerEntry.Section -> DrawerSection(entry.titleRes, startInset)
                    is DrawerEntry.Item -> DrawerRow(entry, lang, startInset, onPick, onToggle)
                }
            }
        }
        BarFade(topInset, atTop = true, Modifier.align(Alignment.TopCenter))
        BarFade(bottomInset, atTop = false, Modifier.align(Alignment.BottomCenter))
    }
}

/** Covers a system bar's inset with the panel color, fading out over the next few dp. Draws only; touches pass through. */
@Composable
private fun BarFade(inset: Dp, atTop: Boolean, modifier: Modifier) {
    if (inset <= 0.dp) return
    val surface = drawerContainerColor()
    val brush = remember(surface, atTop) {
        val clear = surface.copy(alpha = 0f)
        val stops = if (atTop) {
            arrayOf(0f to surface, 0.75f to surface, 1f to clear)
        } else {
            arrayOf(
                0f to clear,
                0.25f to surface,
                1f to surface,
            )
        }
        Brush.verticalGradient(colorStops = stops)
    }
    Box(modifier.fillMaxWidth().height(inset + 16.dp).background(brush))
}

@Composable
private fun DrawerHeader(startInset: Dp) {
    Text(
        stringResource(R.string.mail_drawer_title),
        modifier = Modifier.padding(start = startInset + 28.dp, top = 12.dp, bottom = 16.dp),
        fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = MiuixTheme.colorScheme.primary,
        maxLines = 1,
    )
}

@Composable
private fun DrawerSection(titleRes: Int, startInset: Dp) {
    Column {
        HorizontalDivider(
            modifier = Modifier.padding(start = startInset + 28.dp, end = RowEndGap + 16.dp, top = 8.dp),
            thickness = 0.5.dp,
            color = MiuixTheme.colorScheme.dividerLine,
        )
        Text(
            stringResource(titleRes),
            modifier = Modifier.padding(start = startInset + 28.dp, top = 16.dp, bottom = 8.dp),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@Composable
private fun DrawerRow(item: DrawerEntry.Item, lang: SearchLang, startInset: Dp, onPick: (MailFilter) -> Unit, onToggle: (Long) -> Unit) {
    val colors = MiuixTheme.colorScheme
    val selected = item.selected
    val textColor = if (selected) colors.primary else colors.onSurface
    val reserveToggle = item.indented || item.key.startsWith("account:")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = RowEndGap)
            .heightIn(min = 48.dp)
            .clip(RowPill)
            .then(if (selected) Modifier.background(colors.primary.copy(alpha = SELECTED_ALPHA)) else Modifier)
            .selectable(selected = selected, role = Role.Tab, onClick = { onPick(item.filter) })
            .padding(start = startInset + if (item.indented) 48.dp else 24.dp, end = if (reserveToggle) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            when (val leading = item.leading) {
                is DrawerLeading.Symbol -> Icon(
                    leading.icon.vector(),
                    contentDescription = null,
                    modifier = Modifier.size(if (item.indented) 20.dp else 24.dp),
                    tint = if (selected) colors.primary else colors.onSurfaceVariantActions,
                )

                is DrawerLeading.Dot -> Box(
                    Modifier
                        .size(10.dp)
                        .background(if (leading.attention) colors.error else leading.color ?: colors.primary, CircleShape),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Text(
            item.title,
            modifier = Modifier.weight(1f),
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.count?.let { count ->
            Text(
                shortCount(count.n, lang),
                modifier = Modifier.padding(start = 12.dp),
                fontSize = 13.sp,
                fontWeight = if (count.level == CountLevel.Total) FontWeight.Normal else FontWeight.Bold,
                color = when (count.level) {
                    CountLevel.Total -> if (selected) colors.primary else colors.onSurfaceVariantSummary
                    CountLevel.Unread -> textColor
                    CountLevel.Warning -> colors.error
                },
                maxLines = 1,
            )
        }
        if (reserveToggle) {
            val accountId = item.expandAccountId
            if (accountId != null) {
                ExpandToggle(item.title, item.expanded, onClick = { onToggle(accountId) })
            } else {
                Spacer(Modifier.width(ToggleSlot))
            }
        }
    }
}

/** The chevron that shows or hides a mailbox's folders; tapping it does not pick the mailbox. */
@Composable
private fun ExpandToggle(title: String, expanded: Boolean, onClick: () -> Unit) {
    val angle = animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    Box(
        Modifier
            .size(ToggleSlot)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            DamailIcons.ExpandMore,
            contentDescription = title,
            modifier = Modifier.graphicsLayer { rotationZ = angle.value },
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}

@Composable
private fun DrawerIcon.vector(): ImageVector = when (this) {
    DrawerIcon.Inbox -> DamailIcons.Inbox
    DrawerIcon.Star -> DamailIcons.Star
    DrawerIcon.Important -> DamailIcons.Important
    DrawerIcon.Reply -> DamailIcons.Reply
    DrawerIcon.Waiting -> DamailIcons.Waiting
    DrawerIcon.Unread -> DamailIcons.MarkUnread
    DrawerIcon.Send -> DamailIcons.Send
    DrawerIcon.Mail -> DamailIcons.Mail
    DrawerIcon.Junk -> DamailIcons.Junk
    DrawerIcon.Risky -> DamailIcons.Shield
    DrawerIcon.Folder -> DamailIcons.Folder
}

package app.damail.android.feature.mail.list

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalPageColor
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.tabs.AllMailTabColor
import app.damail.android.feature.mail.tabs.color
import app.damail.android.feature.mail.tabs.title
import app.damail.android.feature.mail.tabs.vector
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private val PillHeight = 40.dp
private val PillWidth = 62.dp
private val PillGap = 8.dp
private val PillPadding = 18.dp
private val IconSize = 22.dp
private val IconGap = 6.dp

/** Share of the page's width the selected tab takes, but never less than its name needs. */
private const val SELECTED_FRACTION = 0.38f
private val SelectedMaxWidth = 180.dp

/** A long name ends in "…" where the pill has reached this share of the width: the next tab stays in sight. */
private const val WIDEST_FRACTION = 0.62f

/** The name of the selected tab. */
@Composable
internal fun InboxTabs.selectedTitle(): String = when (selected) {
    TAB_PRIMARY -> stringResource(R.string.mail_tab_primary)
    TAB_ALL -> stringResource(R.string.mail_tab_all)
    else -> specs?.firstOrNull { it.id == selected }?.title().orEmpty()
}

/**
 * The categories over an inbox, pinned under its title: the selected one is a colored capsule with its name, the others
 * are grey ones with an icon, dotted when they hold unread mail. Width and color follow one spring that is read in
 * layout and draw only.
 */
@Composable
internal fun CategoryTabs(tabs: InboxTabs, onSelect: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scroll = rememberScrollState()
    var viewport by remember { mutableIntStateOf(0) }
    val pills = pills(tabs.specs)
    val widths = remember { HashMap<String, Int>() }
    KeepSelectedInView(scroll, tabs.selected, pills.indexOfFirst { it.id == tabs.selected }, viewport, widths)
    // The bar's own fade has almost ended where the tabs are. Rows scrolled under them would show between the pills.
    val page = LocalPageColor.current.takeOrElse { MiuixTheme.colorScheme.background }
    val fade = remember(page) {
        Brush.verticalGradient(
            0f to page.copy(alpha = 0f),
            0.35f to page.copy(alpha = 0.85f),
            0.75f to page.copy(alpha = 0.85f),
            1f to page.copy(alpha = 0f),
        )
    }
    Row(
        modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                viewport = constraints.maxWidth
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }.background(fade)
            .alpha(if (enabled) 1f else 0.4f)
            .horizontalScroll(scroll)
            // The pills are 40 dp high in a 48 dp touch target: 8 dp above them, 12 dp below.
            .padding(start = PageMargin, end = PageMargin, top = 4.dp, bottom = 8.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(PillGap),
    ) {
        pills.forEach { (id, name, icon, color) ->
            key(id) {
                Tab(
                    name = name,
                    icon = icon,
                    color = color,
                    selected = id == tabs.selected,
                    unread = id in tabs.unread,
                    enabled = enabled,
                    viewport = { viewport },
                    onSelectedWidth = { widths[id] = it },
                    onClick = { onSelect(id) },
                )
            }
        }
    }
}

private data class Pill(val id: String, val name: String, val icon: ImageVector, val color: Color)

/** "All Mail" is behind the user's tabs: not before it is known which ones there are. */
@Composable
private fun pills(specs: List<InboxTabSpec>?): List<Pill> = buildList {
    add(Pill(TAB_PRIMARY, stringResource(R.string.mail_tab_primary), DamailIcons.Primary, AppleColors.Blue))
    specs?.forEach { add(Pill(it.id, it.title(), it.icon.vector, it.color.color)) }
    if (specs != null) add(Pill(TAB_ALL, stringResource(R.string.mail_tab_all), DamailIcons.AllInbox, AllMailTabColor))
}

/**
 * Scrolls so that the selected tab and a bit of the next one are visible. The tabs before it are as wide as any that is not
 * selected; [widths] holds the width each one has when it is, as last measured.
 */
@Composable
private fun KeepSelectedInView(scroll: ScrollState, selected: String, index: Int, viewport: Int, widths: Map<String, Int>) {
    val density = LocalDensity.current
    LaunchedEffect(selected, index, viewport) {
        if (viewport == 0 || index < 0) return@LaunchedEffect
        with(density) {
            val start = (PageMargin + (PillWidth + PillGap) * index).toPx()
            val end = start + maxOf(viewport * SELECTED_FRACTION, SelectedMaxWidth.toPx(), widths[selected]?.toFloat() ?: 0f)
            val peek = (PillWidth / 2 + PillGap).toPx()
            val target =
                when {
                    start - peek < scroll.value -> start - peek
                    end + peek > scroll.value + viewport -> end + peek - viewport
                    else -> return@LaunchedEffect
                }
            scroll.animateScrollTo(target.roundToInt().coerceAtLeast(0), spring(dampingRatio = 0.9f, stiffness = 380f))
        }
    }
}

@Composable
private fun Tab(
    name: String,
    icon: ImageVector,
    color: Color,
    selected: Boolean,
    unread: Boolean,
    enabled: Boolean,
    viewport: () -> Int,
    onSelectedWidth: (Int) -> Unit,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val unreadText = stringResource(R.string.mail_view_unread)
    val source = remember { MutableInteractionSource() }
    val progress = animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.82f, stiffness = 420f), label = "tab")
    val grey = colors.surfaceContainerHigh
    val quiet = colors.onSurfaceVariantSummary
    Box(
        Modifier
            .height(48.dp)
            .selectable(selected, source, indication = null, enabled = enabled, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = name
                if (unread) stateDescription = unreadText
            },
        contentAlignment = Alignment.Center,
    ) {
        Layout(
            content = {
                TabIcon(icon, unread, quiet, grey, progress)
                Text(
                    name,
                    modifier = Modifier.graphicsLayer {
                        alpha = ((progress.value - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    }.clearAndSetSemantics { },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            modifier =
            Modifier
                .height(PillHeight)
                .clip(CircleShape)
                .drawBehind { drawRect(lerp(grey, color, progress.value.coerceIn(0f, 1f))) }
                .indication(source, LocalIndication.current),
        ) { (iconM, nameM), constraints ->
            val image = iconM.measure(Constraints())
            val gap = IconGap.roundToPx()
            val around = image.width + gap + PillPadding.roundToPx() * 2
            val room = (viewport() * WIDEST_FRACTION).roundToInt() - around
            val label = nameM.measure(Constraints(maxWidth = room.coerceAtLeast(0)))
            val p = progress.value.coerceAtLeast(0f)
            val content = image.width + gap + label.width
            val wide =
                maxOf(around + label.width, minOf((viewport() * SELECTED_FRACTION).roundToInt(), SelectedMaxWidth.roundToPx()))
            onSelectedWidth(wide)
            val width = lerp(PillWidth.roundToPx(), wide, p)
            val height = constraints.maxHeight
            layout(width, height) {
                // The icon travels from the middle of the pill to the start of "icon + name".
                val x = lerp((width - image.width) / 2, (width - content) / 2, p.coerceAtMost(1f))
                image.placeRelative(x, (height - image.height) / 2)
                label.placeRelative(x + image.width + gap, (height - label.height) / 2)
            }
        }
    }
}

/** The icon, white on the colored pill; an unread dot at its corner, cut out of the pill by a ring in its color. */
@Composable
private fun TabIcon(icon: ImageVector, unread: Boolean, quiet: Color, pill: Color, progress: State<Float>) {
    val painter = rememberVectorPainter(icon)
    Box(
        Modifier.size(IconSize).drawBehind {
            val p = progress.value.coerceIn(0f, 1f)
            val tint = lerp(quiet, Color.White, p)
            with(painter) { draw(size, colorFilter = ColorFilter.tint(tint)) }
            if (unread && p < 1f) {
                val center = Offset(size.width - 1.dp.toPx(), 2.dp.toPx())
                drawCircle(pill, radius = 5.5.dp.toPx() * (1 - p), center = center)
                drawCircle(tint, radius = 4.dp.toPx() * (1 - p), center = center)
            }
        },
    )
}

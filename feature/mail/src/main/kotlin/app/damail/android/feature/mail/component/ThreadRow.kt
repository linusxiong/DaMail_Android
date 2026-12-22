package app.damail.android.feature.mail.component

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.Priority
import app.damail.android.core.model.Risk
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.model.WaitingInfo
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalDarkTheme
import app.damail.android.core.ui.theme.LocalPageColor
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.list.RowAction
import app.damail.android.feature.mail.search.SearchLang
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a tap, long press, swipe or menu entry on a row does; created once per list. */
class RowCallbacks(
    val onOpen: (ThreadSummary) -> Unit,
    val onToggle: (String) -> Unit,
    val onLongPress: (String) -> Unit,
    /** An action on a single row: swiped, or chosen from its action sheet. */
    val onSwipe: (RowAction, String) -> Unit,
    /** Moves a row to a folder (row, folder id); null: the action sheet does not offer it. */
    val onMove: ((String, Long) -> Unit)? = null,
)

/** A name from the navigation data with its color. */
internal data class NamedColor(val name: String, val color: Color)

/**
 * What rows show of the navigation data, compared by value: its counters and sync times change with every event, and
 * rows that got the data itself were all drawn anew each time.
 */
internal data class RowNames(val mailboxes: Map<Long, NamedColor>, val categories: Map<String, NamedColor>) {
    fun category(key: String): NamedColor = categories[key] ?: NamedColor(key, ServerColors.parse(null))
}

internal fun rowNames(nav: MailNav) = RowNames(
    mailboxes = nav.accountById.mapValues { (id, a) -> NamedColor(a.name.ifBlank { a.email }, ServerColors.forAccount(id, a.color)) },
    categories = nav.categories.associate { it.key to NamedColor(nav.categoryName(it.key), ServerColors.parse(it.color)) },
)

/** Everything the rows of one list share. The same instance while the list stays the same, so rows are skipped. */
internal class RowStyle(
    val texts: RowTexts,
    val names: RowNames,
    /** Name the mailbox of each row: the list holds mail of several. */
    val showSource: Boolean,
    /** Categories the list is about, not repeated on its rows. */
    val hiddenCategories: Set<String>,
    val swipe: SwipeSpec,
    /** What the outermost button of the end side does; null where rows cannot be swiped away. */
    val swipeAway: RowAction?,
    /** One for all rows: every painter of its own rasterizes the glyph again. */
    val chevron: Painter,
)

/** Multi-select as the rows see it. [on] turns at once, [progress] goes from 0 to 1 while the check circles slide in. */
@Stable
internal class SelectMode(val on: State<Boolean>, val progress: State<Float>) {
    /** Something of the circles is visible. */
    val circles: State<Boolean> = derivedStateOf { progress.value > 0f }
}

// Metrics, from the start edge: state marks, avatar, text.
private val StateColumn = 28.dp
private val StateStart = 6.dp
private val AvatarSize = 44.dp
private val TextGap = 10.dp
private val TextStart = StateStart + StateColumn + AvatarSize + TextGap

/** How far a row moves aside for the check circle. */
private val CheckShift = 36.dp
private val CheckSize = 24.dp
private val SwipedCorner = 20.dp

private val QuietCategories = setOf("notification", "marketing", "spam", "social", "important")

private val LineStyle = TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

/**
 * One conversation, laid out like a row of Apple's Mail: marks for unread, flagged and needs-reply, the avatar, then
 * sender and date, subject, and two lines of preview (or who an answer is awaited from). A row with labels or a mailbox
 * to name gives them its fourth line, so rows keep one height.
 *
 * [selected] is a plain value: a state that all rows read, even through `derivedStateOf`, runs all of them whenever the
 * list around them is composed in the same pass (docs/spec/performance.md).
 */
@Composable
internal fun ThreadRow(
    thread: ThreadSummary,
    style: RowStyle,
    selected: Boolean,
    select: SelectMode,
    swipes: SwipeGroup,
    callbacks: RowCallbacks,
    onMore: (ThreadSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val id = thread.threadId
    val texts = style.texts
    val swipe = remember(swipes) { swipes.row() }
    val read = if (thread.unread) RowAction.Read else RowAction.Unread
    val flag = if (thread.flagged) RowAction.Unstar else RowAction.Star
    SwipeableRow(
        swipe = swipe,
        spec = style.swipe,
        enabled = !select.on.value,
        startButton = {
            SwipeButton(
                if (thread.unread) DamailIcons.MarkRead else DamailIcons.MarkUnread,
                if (thread.unread) texts.read else texts.unread,
                AppleColors.Blue,
            ) { callbacks.onSwipe(read, id) }
        },
        endButtons = {
            buildList {
                val more = if (LocalDarkTheme.current) MoreDark else MoreLight
                add(SwipeButton(DamailIcons.More, texts.more, more) { onMore(thread) })
                val flagText = if (thread.flagged) texts.unflag else texts.flag
                add(SwipeButton(DamailIcons.FlagFilled, flagText, AppleColors.Flag) { callbacks.onSwipe(flag, id) })
                when (style.swipeAway) {
                    null -> Unit

                    RowAction.Archive -> add(
                        SwipeButton(DamailIcons.Archive, texts.archive, AppleColors.Indigo, removes = true) {
                            callbacks.onSwipe(RowAction.Archive, id)
                        },
                    )

                    else -> add(
                        SwipeButton(DamailIcons.Delete, texts.delete, AppleColors.Red, removes = true) {
                            callbacks.onSwipe(style.swipeAway, id)
                        },
                    )
                }
            }
        },
        modifier = modifier,
    ) {
        val colors = MiuixTheme.colorScheme
        val page = LocalPageColor.current.takeOrElse { colors.background }
        val swiped = colors.surfaceContainerHigh
        val tint = colors.primary.copy(alpha = 0.10f)
        val divider = colors.dividerLine
        Box(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawRowBackground(swipe.offset, page, swiped, if (selected) tint else Color.Transparent) }
                .combinedClickable(
                    onClick = {
                        when {
                            swipes.close() -> Unit
                            select.on.value -> callbacks.onToggle(id)
                            else -> callbacks.onOpen(thread)
                        }
                    },
                    onLongClick = { if (!swipes.close()) callbacks.onLongPress(id) },
                ).semantics {
                    if (select.on.value) this.selected = selected
                    customActions = rowActions(texts, thread, style.swipeAway, read, flag, callbacks, onMore)
                }.drawBehind {
                    if (swipe.offset == 0f) {
                        val y = size.height - 0.25.dp.toPx()
                        val start = (TextStart + CheckShift * select.progress.value).toPx()
                        drawLine(divider, Offset(start, y), Offset(size.width - PageMargin.toPx(), y), strokeWidth = 0.5.dp.toPx())
                    }
                },
        ) {
            SelectionMark(selected, select, Modifier.align(Alignment.CenterStart))
            RowContent(thread, style, select)
        }
    }
}

@Composable
private fun RowContent(thread: ThreadSummary, style: RowStyle, select: SelectMode) {
    val texts = style.texts
    Row(Modifier.besideCheck(select).padding(start = StateStart, end = PageMargin, top = 10.dp, bottom = 10.dp)) {
        StateMarks(thread, texts)
        SenderAvatar(
            name = thread.from.name,
            address = thread.from.address,
            size = AvatarSize,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.width(TextGap))
        Column(Modifier.weight(1f)) {
            Header(thread, style, select)
            Subject(thread, texts, select)
            val tags = rowTags(thread, style)
            Preview(thread, texts, lines = if (tags == null) 2 else 1)
            if (tags != null) Tags(tags, thread.labels, texts)
        }
    }
}

/**
 * Moves the row aside for the check circle. Only the place follows the animation. The width changes once, when a circle
 * begins to show or is gone: every other width lays out all texts of all rows again, and their lines break differently.
 */
private fun Modifier.besideCheck(select: SelectMode) = layout { measurable, constraints ->
    val room = if (select.circles.value) CheckShift.roundToPx() else 0
    val width = (constraints.maxWidth - room).coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative((CheckShift.toPx() * select.progress.value).roundToInt(), 0)
    }
}

/** Keeps what is aligned to the end of the row there while [besideCheck] moves everything else. */
private fun Modifier.staysAtEnd(select: SelectMode) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val x = if (select.circles.value) CheckShift.toPx() * (1f - select.progress.value) else 0f
        placeable.placeRelative(x.roundToInt(), 0)
    }
}

private val MoreLight = Color(0xFFC7C7CC)
private val MoreDark = Color(0xFF636366)

/** The swipe actions for screen readers, which cannot swipe a row. */
private fun rowActions(
    texts: RowTexts,
    thread: ThreadSummary,
    away: RowAction?,
    read: RowAction,
    flag: RowAction,
    callbacks: RowCallbacks,
    onMore: (ThreadSummary) -> Unit,
): List<CustomAccessibilityAction> {
    fun action(label: String, block: () -> Unit) = CustomAccessibilityAction(label) {
        block()
        true
    }
    return listOfNotNull(
        away?.let { action(if (it == RowAction.Archive) texts.archive else texts.delete) { callbacks.onSwipe(it, thread.threadId) } },
        action(if (thread.unread) texts.read else texts.unread) { callbacks.onSwipe(read, thread.threadId) },
        action(if (thread.flagged) texts.unflag else texts.flag) { callbacks.onSwipe(flag, thread.threadId) },
        action(texts.more) { onMore(thread) },
    )
}

/** Nothing at rest (the page shows through); moved aside the row is a grey card, rounded where it leaves the edge. */
private fun DrawScope.drawRowBackground(offset: Float, page: Color, swiped: Color, tint: Color) {
    if (offset != 0f) {
        val color = lerp(page, swiped, (abs(offset) / 48.dp.toPx()).coerceIn(0f, 1f))
        val corner = CornerRadius(SwipedCorner.toPx().coerceAtMost(abs(offset)))
        val left = if (offset > 0) corner else CornerRadius.Zero
        val right = if (offset < 0) corner else CornerRadius.Zero
        drawPath(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), left, right, right, left)) }, color)
    }
    if (tint != Color.Transparent) drawRect(tint)
}

@Composable
private fun SelectionMark(checked: Boolean, select: SelectMode, modifier: Modifier = Modifier) {
    if (!select.circles.value) return
    Icon(
        if (checked) DamailIcons.CheckCircleFilled else DamailIcons.Circle,
        contentDescription = null,
        modifier =
        modifier.padding(start = PageMargin - 2.dp).size(CheckSize + 2.dp).graphicsLayer {
            val p = select.progress.value
            alpha = p
            translationX = -(1f - p) * (CheckShift + PageMargin).toPx()
        },
        tint = if (checked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.6f),
    )
}

/** Unread dot with the flag under it; the reply arrow only when neither takes its place. */
@Composable
private fun StateMarks(thread: ThreadSummary, texts: RowTexts) {
    Column(
        Modifier.width(StateColumn).height(AvatarSize + 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (thread.unread) {
            Box(
                Modifier.size(10.dp).background(MiuixTheme.colorScheme.primary, CircleShape).semantics {
                    contentDescription = texts.unread
                },
            )
        }
        if (thread.flagged) {
            Icon(DamailIcons.FlagFilled, texts.flagged, Modifier.size(16.dp), tint = AppleColors.Flag)
        } else if (!thread.unread && thread.wantsReply) {
            Icon(DamailIcons.Reply, texts.tagNeedsReply, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        }
    }
}

private val ThreadSummary.wantsReply: Boolean get() = hasNeedsReply || insight?.needsReply == true

/** The marks column has no room for the reply arrow. */
private val ThreadSummary.replyMarkHidden: Boolean get() = unread || flagged

@Composable
private fun Header(thread: ThreadSummary, style: RowStyle, select: SelectMode) {
    val texts = style.texts
    val date = remember(thread.lastDate, texts) { listDate(thread.lastDate, texts.yesterday) }
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Line(texts.sender(thread), 17.sp, 22.sp, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold)
            if (thread.messageCount > 1) {
                Line(thread.messageCount.toString(), 13.sp, 22.sp, Modifier.padding(start = 5.dp), color = secondary)
            }
        }
        Line(date, 15.sp, 22.sp, Modifier.staysAtEnd(select).padding(start = 8.dp), color = secondary)
        Icon(
            style.chevron,
            contentDescription = null,
            // The glyph sits in the middle of its box: pull it out so its tip, not the box, ends at the margin.
            modifier = Modifier.staysAtEnd(select).padding(start = 2.dp).size(16.dp).graphicsLayer { translationX = 4.dp.toPx() },
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.65f),
        )
    }
}

@Composable
private fun Subject(thread: ThreadSummary, texts: RowTexts, select: SelectMode) {
    val icon = Modifier.staysAtEnd(select).size(16.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Line(thread.subject.ifBlank { texts.noSubject }, 15.sp, 20.sp, Modifier.weight(1f))
        when (thread.risk) {
            Risk.Dangerous -> Icon(DamailIcons.Warning, texts.riskDangerous, icon, tint = MiuixTheme.colorScheme.error)
            Risk.Suspicious -> Icon(DamailIcons.Warning, texts.riskSuspicious, icon, tint = AppleColors.Orange)
            else -> Unit
        }
        if (thread.hasAttachments) {
            Icon(DamailIcons.Attach, texts.attachment, icon, tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        }
    }
}

@Composable
private fun Preview(thread: ThreadSummary, texts: RowTexts, lines: Int) {
    val waiting = thread.waiting
    val text = if (waiting != null) rememberWaitingText(waiting, texts) else thread.snippet
    Line(
        text,
        15.sp,
        20.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        minLines = lines,
        maxLines = lines,
    )
}

/** Who we wait on, for how long, and how fast they usually answer. */
@Composable
private fun rememberWaitingText(waiting: WaitingInfo, texts: RowTexts): String =
    remember(waiting.sentAt, waiting.to, waiting.baselineHours, texts) {
        val sent = runCatching { Instant.parse(waiting.sentAt).toEpochMilli() }.getOrNull()
        val hours = if (sent != null) (System.currentTimeMillis() - sent) / 3_600_000.0 else 0.0
        val who = waiting.to.name?.takeIf { it.isNotBlank() } ?: waiting.to.address ?: texts.them
        texts.waitingFor(who, texts.waited(hours)) + (waiting.baselineHours?.let { texts.usually(texts.waited(it)) } ?: "")
    }

/** What the last line of a row names: words of its own (importance, category, reply, reminder) and its mailbox. */
private class RowTags(val words: List<Pair<String, Color?>>, val source: String?, val sourceColor: Color, val moreSources: Int)

@Composable
private fun rowTags(thread: ThreadSummary, style: RowStyle): RowTags? {
    val texts = style.texts
    val sources = if (style.showSource) thread.accountIds.distinct().mapNotNull { style.names.mailboxes[it] } else emptyList()
    val category = thread.insight?.category?.takeIf { it.isNotBlank() && it !in QuietCategories && it !in style.hiddenCategories }
    val words =
        buildList {
            if (thread.waiting?.followUp?.status == FollowUpStatus.Due) add(texts.reminderDue to MiuixTheme.colorScheme.error)
            if (thread.insight?.priority == Priority.High) add(texts.tagImportant to MiuixTheme.colorScheme.error)
            if (thread.wantsReply && thread.replyMarkHidden) add(texts.tagNeedsReply to AppleColors.Orange)
            if (category != null) style.names.category(category).let { add(it.name to it.color) }
        }
    if (words.isEmpty() && thread.labels.isEmpty() && sources.isEmpty()) return null
    val first = sources.firstOrNull()
    return RowTags(
        words,
        first?.name,
        first?.color ?: Color.Unspecified,
        sources.size - 1,
    )
}

/** One line: the words give way (a second line would make busy rows taller than quiet ones), the mailbox keeps its place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tags(tags: RowTags, labels: List<LabelBrief>, texts: RowTexts) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tags.source != null) Source(tags.source, tags.sourceColor, tags.moreSources)
        // Only when there are any: an empty FlowRow would still take the gap to the mailbox.
        if (tags.words.isNotEmpty() || labels.isNotEmpty()) {
            FlowRow(
                Modifier.weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                maxLines = 1,
            ) {
                tags.words.forEach { (text, color) -> Tag(text, color) }
                labels.take(2).forEach { label -> Tag(label.displayName(texts.lang), ServerColors.parseOrNull(label.color)) }
                if (labels.size > 2) Tag("+${labels.size - 2}", MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

private fun LabelBrief.displayName(lang: SearchLang) =
    names[if (lang == SearchLang.Zh) "zh-CN" else "en"]?.takeIf { it.isNotBlank() } ?: name

@Composable
private fun Source(name: String, color: Color, more: Int) {
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(Modifier.widthIn(max = 140.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(5.dp))
        Line(name, 13.sp, 20.sp, Modifier.weight(1f, fill = false), color = secondary)
        if (more > 0) Line("+$more", 13.sp, 20.sp, Modifier.padding(start = 3.dp), color = secondary)
    }
}

/** A colored word. Server colors are made for fills: as text they are moved towards black or white to stay readable. */
@Composable
private fun Tag(text: String, color: Color?) {
    val base = color ?: MiuixTheme.colorScheme.primary
    val readable = if (LocalDarkTheme.current) lerp(base, Color.White, 0.25f) else lerp(base, Color.Black, 0.25f)
    Line(text, 13.sp, 20.sp, color = readable)
}

/** Text that takes exactly [lineHeight] per line, whatever script it is in: rows with the same lines are equally tall. */
@Composable
private fun Line(
    text: String,
    size: TextUnit,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    weight: FontWeight = FontWeight.Normal,
    minLines: Int = 1,
    maxLines: Int = 1,
) {
    Text(
        text,
        // A fallback font (Chinese, emoji, arrows) makes its lines taller than asked for: the row must not follow.
        modifier =
        modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val height = lineHeight.roundToPx() * maxLines
            layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
        },
        color = color,
        fontSize = size,
        fontWeight = weight,
        lineHeight = lineHeight,
        minLines = minLines,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = LineStyle,
    )
}

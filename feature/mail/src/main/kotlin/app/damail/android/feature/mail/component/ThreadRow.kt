package app.damail.android.feature.mail.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.Priority
import app.damail.android.core.model.Risk
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.model.WaitingInfo
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.list.RowAction
import app.damail.android.feature.mail.search.SearchLang
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant

/** What a tap, long press or swipe on a row does; created once per list. */
class RowCallbacks(
    val onOpen: (ThreadSummary) -> Unit,
    val onToggle: (String) -> Unit,
    val onLongPress: (String) -> Unit,
    val onSwipe: (RowAction, String) -> Unit,
)

/** Swipe specs and the actions they trigger for the current list. */
class SwipeConfig(val start: SwipeSpec?, val startAction: RowAction?, val end: SwipeSpec?, val endAction: RowAction?)

/** Where the row divider starts: under the text, not under the avatar. */
private val DividerStart = 60.dp
private val Star = Color(0xFFFFB400)
private val Orange = Color(0xFFFA8C16)
private val QuietCategories = setOf("notification", "marketing", "spam", "social", "important")

/**
 * One conversation: avatar (tap to select), sender, count, attachment/star/risk marks and date,
 * subject, snippet or waiting info, then small tags. Unread rows have a dot and bold text.
 * Selection is read through [selection] so toggling one row recomposes only that row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ThreadRow(
    thread: ThreadSummary,
    texts: RowTexts,
    nav: MailNav,
    showSource: Boolean,
    selection: State<Set<String>>,
    swipe: SwipeConfig,
    callbacks: RowCallbacks,
    modifier: Modifier = Modifier,
) {
    val id = thread.threadId
    val selected by remember(id, selection) { derivedStateOf { id in selection.value } }
    val selecting by remember(selection) { derivedStateOf { selection.value.isNotEmpty() } }
    SwipeableRow(
        startAction = swipe.start,
        endAction = swipe.end,
        enabled = !selecting,
        onSwiped = { value ->
            val action = if (value == SwipeValue.Start) swipe.startAction else swipe.endAction
            if (action != null) callbacks.onSwipe(action, id)
        },
        modifier = modifier,
    ) {
        val surface = MiuixTheme.colorScheme.surface
        val primary = MiuixTheme.colorScheme.primary
        val divider = MiuixTheme.colorScheme.dividerLine
        Row(
            Modifier
                .fillMaxWidth()
                .background(surface)
                .background(if (selected) primary.copy(alpha = 0.10f) else Color.Transparent)
                .combinedClickable(
                    onClick = { if (selection.value.isNotEmpty()) callbacks.onToggle(id) else callbacks.onOpen(thread) },
                    onLongClick = { callbacks.onLongPress(id) },
                )
                .drawBehind {
                    val y = size.height - 0.5.dp.toPx()
                    drawLine(divider, Offset(DividerStart.toPx(), y), Offset(size.width, y), strokeWidth = 0.5.dp.toPx())
                }
                .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier.size(48.dp).clickable(role = Role.Checkbox, onClickLabel = texts.select) { callbacks.onToggle(id) },
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Box(Modifier.size(40.dp).background(primary, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(
                            DamailIcons.Check,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                } else {
                    SenderAvatar(name = thread.from.name, address = thread.from.address, size = 40.dp)
                }
            }
            Column(Modifier.weight(1f)) {
                Header(thread, texts)
                Text(
                    thread.subject.ifBlank { texts.noSubject },
                    fontSize = 14.sp,
                    fontWeight = if (thread.unread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Preview(thread, texts)
                Tags(thread, texts, nav, showSource)
            }
        }
    }
}

@Composable
private fun Header(thread: ThreadSummary, texts: RowTexts) {
    val sender =
        if (thread.participants.isNotEmpty()) {
            thread.participants.joinToString(texts.participantSep)
        } else {
            thread.from.name?.takeIf { it.isNotBlank() } ?: thread.from.address ?: texts.unknownSender
        }
    val date = remember(thread.lastDate) { Dates.short(thread.lastDate) }
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (thread.unread) Box(Modifier.size(7.dp).background(MiuixTheme.colorScheme.primary, CircleShape))
        Text(
            sender,
            modifier = Modifier.weight(1f),
            fontSize = 15.sp,
            fontWeight = if (thread.unread) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (thread.messageCount > 1) Text(thread.messageCount.toString(), fontSize = 12.sp, color = secondary, maxLines = 1)
        when (thread.risk) {
            Risk.Dangerous -> Icon(DamailIcons.Warning, texts.riskDangerous, Modifier.size(14.dp), tint = MiuixTheme.colorScheme.error)
            Risk.Suspicious -> Icon(DamailIcons.Warning, texts.riskSuspicious, Modifier.size(14.dp), tint = Orange)
            else -> Unit
        }
        if (thread.hasAttachments) Icon(DamailIcons.Attach, null, Modifier.size(14.dp), tint = secondary)
        if (thread.flagged) Icon(DamailIcons.StarFilled, null, Modifier.size(14.dp), tint = Star)
        Text(date, fontSize = 12.sp, color = secondary, maxLines = 1)
    }
}

@Composable
private fun Preview(thread: ThreadSummary, texts: RowTexts) {
    val waiting = thread.waiting
    if (waiting != null) {
        WaitingLine(waiting, texts)
    } else if (thread.snippet.isNotBlank()) {
        Text(
            thread.snippet,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Who we wait on, for how long, and how fast they usually answer. */
@Composable
private fun WaitingLine(waiting: WaitingInfo, texts: RowTexts) {
    val status =
        remember(waiting.sentAt, waiting.to, waiting.baselineHours) {
            val sent = runCatching { Instant.parse(waiting.sentAt).toEpochMilli() }.getOrNull()
            val hours = if (sent != null) (System.currentTimeMillis() - sent) / 3_600_000.0 else 0.0
            val who = waiting.to.name?.takeIf { it.isNotBlank() } ?: waiting.to.address ?: texts.them
            texts.waitingFor(who, texts.waited(hours)) + (waiting.baselineHours?.let { texts.usually(texts.waited(it)) } ?: "")
        }
    val due = waiting.followUp?.status == FollowUpStatus.Due
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            status,
            modifier = Modifier.weight(1f, fill = false),
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (due) Tag(texts.reminderDue, MiuixTheme.colorScheme.error)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tags(thread: ThreadSummary, texts: RowTexts, nav: MailNav, showSource: Boolean) {
    val insight = thread.insight
    val sources = if (showSource) thread.accountIds.distinct().mapNotNull { nav.accountById[it] } else emptyList()
    val category = insight?.category?.takeIf { it.isNotBlank() && it !in QuietCategories }
    val needsReply = thread.hasNeedsReply || insight?.needsReply == true
    val important = insight?.priority == Priority.High
    val hasTags = important || category != null || needsReply || thread.labels.isNotEmpty()
    if (!hasTags && sources.isEmpty()) return
    // One line: the tags give way (a second line would make busy rows taller than quiet ones), the mailbox keeps its place.
    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Only when there are tags: an empty FlowRow would still take the gap to the mailbox.
        if (hasTags) {
            FlowRow(
                Modifier.weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                maxLines = 1,
            ) {
                if (important) Tag(texts.tagImportant, MiuixTheme.colorScheme.error)
                if (category != null) Tag(nav.categoryName(category), ServerColors.parse(nav.categoryColor(category)))
                if (needsReply) Tag(texts.tagNeedsReply, Orange)
                LabelTags(thread.labels, texts.lang)
            }
        }
        if (sources.isNotEmpty()) {
            Source(
                sources.first().name.ifBlank {
                    sources.first().email
                },
                ServerColors.forAccount(sources.first().id, sources.first().color),
                sources.size - 1,
            )
        }
    }
}

@Composable
private fun LabelTags(labels: List<LabelBrief>, lang: SearchLang) {
    labels.take(2).forEach { label ->
        val name = label.names[if (lang == SearchLang.Zh) "zh-CN" else "en"]?.takeIf { it.isNotBlank() } ?: label.name
        Tag(name, ServerColors.parse(label.color, MiuixTheme.colorScheme.primary))
    }
    if (labels.size > 2) Tag("+${labels.size - 2}", MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

@Composable
private fun Source(name: String, color: Color, more: Int) {
    Row(Modifier.widthIn(max = 120.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(
            name,
            Modifier.weight(1f, fill = false),
            fontSize = 10.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (more >
            0
        ) {
            Text("+$more", Modifier.padding(start = 2.dp), fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text,
        modifier = Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
        fontSize = 10.sp,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

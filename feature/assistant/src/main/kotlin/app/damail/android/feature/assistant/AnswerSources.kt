package app.damail.android.feature.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** How many sources show before "Show all". */
internal const val COLLAPSED_SOURCES = 3

/**
 * The emails an answer cites, under the answer: a small label, then one row per email in the order the answer
 * numbered them. A row shows the number, the subject and "sender · date"; a tap opens the thread through
 * [onOpen]. Each row looks its email up on its own ([lookup], remembered by the repository), so only the rows
 * on screen cost a request: the first [COLLAPSED_SOURCES], the rest after "Show all". An email already looked up
 * ([known]) is there on the first frame, so scrolling back to an answer does not flash placeholders.
 */
@Composable
internal fun AnswerSources(
    ids: List<Long>,
    known: (Long) -> AssistantMessageRef?,
    lookup: suspend (Long) -> AssistantMessageRef?,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ids.isEmpty()) return
    var showAll by rememberSaveable { mutableStateOf(false) }
    val visible = if (showAll) ids.size else minOf(ids.size, COLLAPSED_SOURCES)
    Column(modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.assistant_sources),
            Modifier.padding(bottom = 2.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        for (index in 0 until visible) {
            key(ids[index]) { SourceRow(number = index + 1, id = ids[index], known, lookup, onOpen) }
        }
        if (visible < ids.size) ShowAllRow(ids.size) { showAll = true }
    }
}

private sealed interface SourceState {
    data object Loading : SourceState

    data object Unavailable : SourceState

    data class Ready(val email: AssistantMessageRef) : SourceState
}

@Composable
private fun SourceRow(
    number: Int,
    id: Long,
    known: (Long) -> AssistantMessageRef?,
    lookup: suspend (Long) -> AssistantMessageRef?,
    onOpen: (Long) -> Unit,
) {
    val state by produceState<SourceState>(known(id)?.let(SourceState::Ready) ?: SourceState.Loading, id, lookup) {
        value = lookup(id)?.let { SourceState.Ready(it) } ?: SourceState.Unavailable
    }
    val colors = MiuixTheme.colorScheme
    val unavailable = state is SourceState.Unavailable
    val openLabel = stringResource(R.string.assistant_open_email)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !unavailable, onClickLabel = openLabel, role = Role.Button) { onOpen(id) }
            .heightIn(min = ROW_HEIGHT)
            .padding(vertical = ROW_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        NumberBadge(number, dimmed = unavailable)
        Column(Modifier.weight(1f)) {
            when (val s = state) {
                SourceState.Loading -> {
                    PlaceholderLine(widthFraction = 0.62f, lineHeight = SUBJECT_LINE, barHeight = 12.dp)
                    PlaceholderLine(widthFraction = 0.34f, lineHeight = DETAIL_LINE, barHeight = 9.dp)
                }

                SourceState.Unavailable ->
                    Text(
                        stringResource(R.string.assistant_email_unavailable),
                        color = colors.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                        lineHeight = SUBJECT_LINE_SP,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                is SourceState.Ready -> {
                    val email = s.email
                    Text(
                        email.subject.ifBlank { stringResource(R.string.assistant_no_subject) },
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        lineHeight = SUBJECT_LINE_SP,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val detail = sourceDetail(email)
                    if (detail.isNotEmpty()) {
                        Text(
                            detail,
                            color = colors.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            lineHeight = DETAIL_LINE_SP,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** "Sender · date" of a cited email; either part may be missing. */
internal fun sourceDetail(email: AssistantMessageRef, date: (String) -> String = { Dates.short(it) }): String =
    listOf(email.from.name?.takeIf { it.isNotBlank() } ?: email.from.address.orEmpty(), date(email.date))
        .filter { it.isNotBlank() }
        .joinToString(" · ")

/** The number the answer's inline marker shows for this email, in the same tint. */
@Composable
private fun NumberBadge(number: Int, dimmed: Boolean) {
    val colors = MiuixTheme.colorScheme
    val tint: Color = if (dimmed) colors.onSurfaceVariantActions else colors.primary
    Box(
        Modifier.size(BADGE).background(tint.copy(alpha = BADGE_ALPHA), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(number.toString(), color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Same height as the text line it stands in for, so the row does not change size when the email arrives. */
@Composable
private fun PlaceholderLine(widthFraction: Float, lineHeight: Dp, barHeight: Dp) {
    Box(Modifier.fillMaxWidth().height(lineHeight), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .fillMaxWidth(widthFraction)
                .height(barHeight)
                .background(MiuixTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(barHeight / 2)),
        )
    }
}

@Composable
private fun ShowAllRow(count: Int, onClick: () -> Unit) {
    val subdued = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = SHOW_ALL_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        Box(Modifier.size(BADGE), contentAlignment = Alignment.Center) {
            Icon(DamailIcons.ExpandMore, contentDescription = null, Modifier.size(20.dp), tint = subdued)
        }
        Text(stringResource(R.string.assistant_sources_show_all, count), color = subdued, fontSize = 14.sp)
    }
}

private val BADGE = 22.dp
private const val BADGE_ALPHA = 0.14f
private val ROW_HEIGHT = 52.dp
private val ROW_PADDING = 6.dp
private val ROW_GAP = 12.dp
private val SHOW_ALL_HEIGHT = 44.dp
private val SUBJECT_LINE = 20.dp
private val DETAIL_LINE = 16.dp
private val SUBJECT_LINE_SP = 20.sp
private val DETAIL_LINE_SP = 16.sp

package app.damail.android.feature.mail.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalPageColor
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.ServerColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val IconColumn = 28.dp
private val IconGap = 14.dp
private val RowMinHeight = 50.dp

/** Recent searches shown before "Show all": with the keyboard up the quick filters stay in sight. */
internal const val RECENT_COLLAPSED = 3

/**
 * What to search for, as plain rows edge to edge: recent searches (swipe left or long press removes one) and quick
 * filters for an empty field, the typed text and its completions otherwise. Dragging the list puts the keyboard away.
 */
@Composable
internal fun SuggestionList(
    groups: List<SuggestionGroup>,
    lang: SearchLang,
    contentPadding: PaddingValues,
    onPick: (Suggestion) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onDrag: () -> Unit,
) {
    val state = rememberLazyListState()
    val drag = rememberUpdatedState(onDrag)
    LaunchedEffect(state) {
        state.interactionSource.interactions.collect { if (it is DragInteraction.Start) drag.value() }
    }
    var allRecent by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = contentPadding) {
        groups.forEach { group ->
            val recent = group.kind == GroupKind.Recent
            // One more than fits is shown rather than hidden behind a row of the same height.
            val folded = recent && !allRecent && group.items.size > RECENT_COLLAPSED + 1
            val items = if (folded) group.items.take(RECENT_COLLAPSED) else group.items
            if (group.kind != GroupKind.Run) {
                item(key = "title:${group.kind}", contentType = "title") {
                    SectionTitle(group.title(), onClear = if (recent) onClearHistory else null)
                }
            }
            itemsIndexed(
                items,
                key = { index, s -> if (recent) "recent:${s.insert}" else "${group.kind}:$index" },
                contentType = { _, _ -> if (recent) "recent" else "row" },
            ) { index, s ->
                val divider = folded || index < items.lastIndex
                if (recent) {
                    RecentRow(s, lang, divider, { onPick(s) }, { onRemoveHistory(s.insert) }, Modifier.animateItem())
                } else {
                    SuggestionRow(s, lang, divider, Modifier.clickable(role = Role.Button) { onPick(s) })
                }
            }
            if (folded) {
                item(key = "recent-all", contentType = "all") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { allRecent = true }
                            .heightIn(min = RowMinHeight)
                            .padding(start = PageMargin + IconColumn + IconGap, end = PageMargin),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.mail_search_show_all), fontSize = 17.sp, color = MiuixTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionGroup.title(): String = when (kind) {
    GroupKind.Quick -> stringResource(R.string.mail_search_quick)
    GroupKind.Recent -> stringResource(R.string.mail_search_recent)
    GroupKind.Run, GroupKind.Keys -> stringResource(R.string.mail_search_conditions)
    GroupKind.Values -> stringResource(key?.let { keyRes(it) } ?: R.string.mail_search_conditions)
}

@Composable
private fun SectionTitle(text: String, onClear: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp).padding(start = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f).semantics { heading() },
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onClear != null) {
            val label = stringResource(R.string.mail_search_clear_history)
            Box(
                Modifier
                    .clickable(role = Role.Button, onClick = onClear)
                    .semantics { contentDescription = label }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = PageMargin),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.mail_search_clear), fontSize = 17.sp, color = MiuixTheme.colorScheme.primary)
            }
        }
    }
}

/** Icon (or the color of a label, category, mailbox), text, and a second text or a check mark at the end. */
@Composable
private fun SuggestionRow(s: Suggestion, lang: SearchLang, divider: Boolean, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .rowDivider(divider, start = PageMargin + IconColumn + IconGap, end = PageMargin)
            .heightIn(min = RowMinHeight)
            .padding(horizontal = PageMargin, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(IconColumn), contentAlignment = Alignment.Center) {
            if (s.color != null) {
                Box(Modifier.size(12.dp).background(ServerColors.parse(s.color, colors.primary), CircleShape))
            } else {
                Icon(s.icon(), contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.primary)
            }
        }
        Row(
            Modifier.weight(1f).padding(start = IconGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                s.titleText(lang),
                modifier = Modifier.weight(1f),
                fontSize = 17.sp,
                lineHeight = 22.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            s.descText()?.let {
                Text(
                    it,
                    modifier = Modifier.widthIn(max = 180.dp),
                    fontSize = 15.sp,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (s.on) Icon(DamailIcons.Check, contentDescription = null, modifier = Modifier.size(22.dp), tint = colors.primary)
    }
}

private enum class RecentSwipe { Rest, Removed }

/** A recent search: tap runs it, a swipe to the left or a long press removes it. */
@Composable
private fun RecentRow(s: Suggestion, lang: SearchLang, divider: Boolean, onRun: () -> Unit, onRemove: () -> Unit, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val state = remember { AnchoredDraggableState(RecentSwipe.Rest) }
    val fling = AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold = { it * 0.35f })
    val remove = rememberUpdatedState(onRemove)
    LaunchedEffect(state.settledValue) { if (state.settledValue == RecentSwipe.Removed) remove.value() }
    val trash = rememberVectorPainter(DamailIcons.Delete)
    Box(
        modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                if (state.anchors.positionOf(RecentSwipe.Removed) != -placeable.width.toFloat()) {
                    state.updateAnchors(
                        DraggableAnchors {
                            RecentSwipe.Rest at 0f
                            RecentSwipe.Removed at -placeable.width.toFloat()
                        },
                    )
                }
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .anchoredDraggable(state, reverseDirection = false, orientation = Orientation.Horizontal, flingBehavior = fling)
            .drawBehind {
                val shown = -(state.offset.takeUnless { it.isNaN() } ?: 0f)
                if (shown <= 0f) return@drawBehind
                drawRect(AppleColors.Red, Offset(size.width - shown, 0f), Size(shown, size.height))
                val icon = 24.dp.toPx()
                val margin = 24.dp.toPx()
                if (shown > icon + margin) {
                    translate(size.width - margin - icon, (size.height - icon) / 2) {
                        with(trash) { draw(Size(icon, icon), colorFilter = ColorFilter.tint(Color.White)) }
                    }
                }
            },
    ) {
        SuggestionRow(
            s,
            lang,
            divider,
            Modifier
                .graphicsLayer { translationX = state.offset.takeUnless { it.isNaN() } ?: 0f }
                .background(LocalPageColor.current)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.mail_search_remove_recent),
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRemove()
                    },
                    onClick = onRun,
                ),
        )
    }
}

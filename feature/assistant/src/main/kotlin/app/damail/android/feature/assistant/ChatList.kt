package app.damail.android.feature.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.DamailIcons
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ITEM_SPACING = 12.dp
private val JUMP_BUTTON = 40.dp
private val JUMP_TOUCH = 48.dp
private val JUMP_GAP = 12.dp

private const val CONTENT_USER = 0
private const val CONTENT_ASSISTANT = 1

/**
 * A scroll offset far past the end of any row: asked of the last row it lands on the row's bottom edge (the list
 * clamps what does not fit), so "scroll to the last row, offset END_OFFSET" is "the very end" without having to
 * know how tall that row is.
 */
private const val END_OFFSET = 1 shl 24

/** The chat: [ChatList] with the message rows. */
@Composable
internal fun MessageList(messages: List<ChatMessage>, actions: ChatActions, padding: PaddingValues) {
    ChatList(messages, padding) { message, isLast -> ChatMessageRow(message, isLast, actions) }
}

/**
 * The messages, oldest at the top, scrolled the way ChatGPT and Claude do:
 *
 * - Opened, it shows the end on the first frame ([rememberLazyListState] starts there).
 * - A question just sent scrolls to the top of the screen, and its reply (the last row) is at least as tall as
 *   what is left below the question ([replyMinHeight]), so the question can stay there while the reply is still
 *   short. The list never follows the streaming text: the reader scrolls on their own.
 * - A round button above the input takes you to the end whenever there is more below.
 * - What is at the end stays at the end when the viewport shrinks (keyboard, a growing input) and when rows are
 *   appended or settle after opening (markdown arrives a frame after the row), but never because the streaming
 *   reply grew. Anywhere else the position is left alone, e.g. when the history is refreshed from the server.
 *
 * Rows are keyed by [ChatMessage.key] and typed user/assistant; only the streaming row (the last) gets new
 * parameters per update. The sizes the min height needs are read in the layout phase, so changing them never
 * recomposes a row.
 */
@Composable
internal fun ChatList(
    messages: List<ChatMessage>,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    row: @Composable (message: ChatMessage, isLast: Boolean) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val contentPadding =
        remember(padding, direction) {
            PaddingValues(
                start = padding.calculateStartPadding(direction) + 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                end = padding.calculateEndPadding(direction) + 16.dp,
                bottom = padding.calculateBottomPadding() + 8.dp,
            )
        }
    // The question being answered right now. A brand new chat starts with it already on screen: show it at the top.
    val live = liveQuestionKey(messages)
    val listState =
        rememberLazyListState(
            initialFirstVisibleItemIndex = if (live != null) messages.lastIndex - 1 else messages.lastIndex.coerceAtLeast(0),
            initialFirstVisibleItemScrollOffset = if (live != null) 0 else END_OFFSET,
        )
    val space = remember { ReplySpace() }
    // The question sent from this screen, kept after the answer is done: its reply keeps the room below it.
    // Conversations opened from history have none, so they open without the empty space.
    var sent by remember { mutableStateOf<Long?>(null) }
    val anchor = live ?: sent
    val visibleHeight = remember(listState) { derivedStateOf { listState.layoutInfo.visibleHeight() } }
    // The reply's room is the viewport minus the content padding. The padding is read here, from the same
    // composition that hands it to the list, so a keyboard opening or closing changes the room in the same frame
    // (through layoutInfo it would arrive a frame late and the list would settle on the wrong offset in between).
    val viewportHeight = remember(listState) { derivedStateOf { listState.layoutInfo.viewportSize.height } }
    val density = LocalDensity.current
    val verticalPadding =
        with(density) { contentPadding.calculateTopPadding().roundToPx() + contentPadding.calculateBottomPadding().roundToPx() }
    val latestMessages by rememberUpdatedState(messages)
    val tailStreaming by rememberUpdatedState(messages.lastOrNull()?.streaming == true)
    val scope = rememberCoroutineScope()

    LaunchedEffect(live) {
        val key = live ?: return@LaunchedEffect
        sent = key
        space.scroll?.cancel()
        // Not part of this effect: the answer finishing (a quick failure, "stop") must not cut the animation short.
        space.scroll =
            scope.launch {
                val me = coroutineContext.job
                space.scrollingToQuestion = true
                try {
                    val index = latestMessages.indexOfFirst { it.key == key }
                    if (index >= 0) {
                        // The rows just added may not have been measured yet; scrolling to them before that stops short.
                        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
                        listState.animateScrollToItem(index)
                    }
                } finally {
                    if (space.scroll === me) space.scrollingToQuestion = false
                }
            }
    }
    LaunchedEffect(listState) { listState.keepAtEnd(visibleHeight) { tailStreaming } }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(ITEM_SPACING),
        ) {
            items(
                count = messages.size,
                key = { messages[it].key },
                contentType = { if (messages[it].isUser) CONTENT_USER else CONTENT_ASSISTANT },
            ) { index ->
                val message = messages[index]
                val isLast = index == messages.lastIndex
                val rowModifier =
                    when {
                        message.key == anchor -> Modifier.onSizeChanged { space.questionHeight = it.height }

                        isLast && !message.isUser && index > 0 && messages[index - 1].key == anchor ->
                            Modifier.minReplyHeight(space, viewportHeight, verticalPadding)

                        else -> Modifier
                    }
                // Always a wrapper, so a row keeps its state when it gains or loses a modifier; the minimum height of
                // the newest reply is passed on to the row, which is then as tall as the room it was given.
                Box(rowModifier, propagateMinConstraints = true) { row(message, isLast) }
            }
        }
        val showJump = remember(listState) { derivedStateOf { listState.canScrollForward && !space.scrollingToQuestion } }
        JumpToBottom(
            visible = showJump,
            onClick = { scope.launch { listState.animateScrollToEnd() } },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding() + JUMP_GAP),
        )
    }
}

/** What the layout of the newest reply needs to know, kept out of composition. */
@Stable
internal class ReplySpace {
    /** Height of the question the newest reply answers, as last laid out. */
    var questionHeight by mutableIntStateOf(0)

    /** The list is animating to a just-sent question: more content below is expected, not worth a button. */
    var scrollingToQuestion by mutableStateOf(false)

    /** The animation to the question; plain field, nobody observes it. */
    var scroll: Job? = null
}

/**
 * The key of the question being answered now: the user message right above the last row while that row is still
 * streaming. Null when nothing is being answered. Rows that merely arrive from the server are never "live", so
 * they do not move the list.
 */
internal fun liveQuestionKey(messages: List<ChatMessage>): Long? {
    if (messages.lastOrNull()?.streaming != true) return null
    return messages.getOrNull(messages.lastIndex - 1)?.takeIf { it.isUser }?.key
}

/**
 * Minimum height of the newest reply: what is left of the visible area below the question and the gap between
 * them, so the question can stay at the top while the reply is shorter than the screen.
 */
internal fun replyMinHeight(visibleHeight: Int, questionHeight: Int, spacing: Int): Int =
    (visibleHeight - questionHeight - spacing).coerceAtLeast(0)

/** The part of the list a row can be seen in: the viewport without the content padding on either side. */
private fun LazyListLayoutInfo.visibleHeight(): Int = (viewportSize.height - beforeContentPadding - afterContentPadding).coerceAtLeast(0)

/** [replyMinHeight] as a layout modifier: reads the sizes in the layout phase, so a change only re-measures this row. */
private fun Modifier.minReplyHeight(space: ReplySpace, viewportHeight: State<Int>, verticalPadding: Int): Modifier =
    layout { measurable, constraints ->
        val min =
            replyMinHeight(viewportHeight.value - verticalPadding, space.questionHeight, ITEM_SPACING.roundToPx())
                .coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeable = measurable.measure(constraints.copy(minHeight = min))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

private data class EndSignal(val canScrollForward: Boolean, val scrolling: Boolean, val visibleHeight: Int, val streaming: Boolean)

/**
 * Keeps a list that is at its end at its end while it is resized or gets more rows, without ever chasing the
 * streaming reply. Runs until cancelled.
 *
 * "At the end" is remembered from the previous state, because by the time a change is seen the end has already
 * moved away. While the user (or a scroll animation) moves the list, it simply follows what the list says. After
 * that, a list that can scroll further, that was at the end and that nobody scrolled is the effect of
 * - the viewport changing size (keyboard, the input growing): always followed;
 * - rows being appended or growing otherwise (history from the server, markdown that finished parsing after the
 *   row appeared): followed, unless the last row is streaming: that growth is the reader's to follow.
 */
private suspend fun LazyListState.keepAtEnd(visibleHeight: State<Int>, tailStreaming: () -> Boolean) {
    // The first measure decides where we stand; before it everything reads as "at the end".
    snapshotFlow { layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
    var atEnd: Boolean? = null
    var lastHeight = visibleHeight.value
    snapshotFlow { EndSignal(canScrollForward, isScrollInProgress, visibleHeight.value, tailStreaming()) }
        .collect { s ->
            val resized = s.visibleHeight != lastHeight
            lastHeight = s.visibleHeight
            when {
                atEnd == null || s.scrolling || !s.canScrollForward -> atEnd = !s.canScrollForward
                atEnd == true && (resized || !s.streaming) -> scrollToEnd()
                else -> atEnd = false
            }
        }
}

/** Jumps to the very end: the bottom edge of the last row. */
internal suspend fun LazyListState.scrollToEnd() {
    val last = layoutInfo.totalItemsCount - 1
    if (last >= 0) scrollToItem(last, END_OFFSET)
}

/** Scrolls to the very end with an animation (only the distance that is actually there is animated, see below). */
internal suspend fun LazyListState.animateScrollToEnd() {
    val info = layoutInfo
    val last = info.totalItemsCount - 1
    if (last < 0) return
    val tail = info.visibleItemsInfo.lastOrNull()?.takeIf { it.index == last }
    // A measured last row gives the exact distance, so the animation is one smooth movement; an unmeasured one is
    // brought into view first and the rest is jumped.
    animateScrollToItem(last, if (tail != null) (tail.size - info.visibleHeight()).coerceAtLeast(0) else 0)
    if (canScrollForward) scrollToEnd()
}

@Composable
private fun JumpToBottom(visible: State<Boolean>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.assistant_scroll_to_bottom)
    AnimatedVisibility(visible.value, modifier, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.size(JUMP_TOUCH).clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(JUMP_BUTTON)
                    .shadow(2.dp, CircleShape)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(DamailIcons.ExpandMore, contentDescription = label, tint = MiuixTheme.colorScheme.onSurface)
            }
        }
    }
}

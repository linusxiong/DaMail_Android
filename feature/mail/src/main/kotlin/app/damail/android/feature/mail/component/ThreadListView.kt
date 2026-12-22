package app.damail.android.feature.mail.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.LocalPageScrollBehavior
import app.damail.android.core.ui.component.pullRefreshTexts
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.list.ListContext
import app.damail.android.feature.mail.list.ListPhase
import app.damail.android.feature.mail.list.RowAction
import app.damail.android.feature.mail.list.ThreadListState
import app.damail.android.feature.mail.search.categoryOfQuery
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/**
 * How many rows before the end the next page is requested. A fling passes ten rows in the time of one request; with less
 * than this it runs into the end of the list and stops dead.
 */
private const val LOAD_AHEAD = 20

/**
 * The scrolling list of conversations with pull-to-refresh, paging and the empty/loading/error
 * states (shown as a list item so the list stays pull-able). Rows are keyed by thread id and share
 * one content type. The action sheet behind "More" of a swiped row lives here too, so every page with such a list has it.
 */
@Composable
internal fun ThreadListView(
    state: ThreadListState,
    context: ListContext,
    nav: MailNav,
    contentPadding: PaddingValues,
    rowCallbacks: RowCallbacks,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onRetryMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val texts = rememberRowTexts()
    val style = rememberRowStyle(state, context, nav, texts)
    val current = rememberUpdatedState(state)
    val select = rememberSelectMode(state.selecting)
    val swipes = rememberSwipeGroup()
    var sheetFor by remember { mutableStateOf<ThreadSummary?>(null) }
    LaunchedEffect(state.selecting) { if (state.selecting) swipes.close() }
    // A different list starts at the top, with its own scroll position; the tabs of an inbox keep theirs.
    key(state.filter) {
        rememberSaveableStateHolder().SaveableStateProvider("${state.tab.id}:${state.unreadOnly}") {
            val listState = rememberLazyListState()
            ScrollToTopOnTabReselect(listState)
            StayAtTopOnNewMail(listState)
            LoadMoreNearEnd(listState, current, onLoadMore)
            LaunchedEffect(listState) {
                listState.interactionSource.interactions.filterIsInstance<DragInteraction.Start>().collect { swipes.close() }
            }
            PullToRefresh(
                isRefreshing = state.refreshing,
                onRefresh = onRefresh,
                contentPadding = contentPadding,
                topAppBarScrollBehavior = LocalPageScrollBehavior.current,
                refreshTexts = pullRefreshTexts(),
                modifier = modifier.fillMaxSize(),
            ) {
                LazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
                    if (state.items.isEmpty()) {
                        item(key = "state", contentType = "state") {
                            Box(Modifier.fillParentMaxSize()) { EmptyList(state, onRetry, onLoadMore, onRetryMore) }
                        }
                    } else {
                        items(state.items, key = { it.threadId }, contentType = { "thread" }) { thread ->
                            ThreadRow(
                                thread = thread,
                                style = style,
                                selected = thread.threadId in state.selected,
                                select = select,
                                swipes = swipes,
                                callbacks = rowCallbacks,
                                onMore = { sheetFor = it },
                                // Rows below one that leaves close the gap; new ones are simply there.
                                modifier =
                                Modifier.animateItem(
                                    fadeInSpec = null,
                                    placementSpec = spring(dampingRatio = 0.9f, stiffness = 400f, visibilityThreshold = IntOffset(1, 1)),
                                    fadeOutSpec = tween(FADE_OUT_MILLIS),
                                ),
                            )
                        }
                        if (state.loadingMore || state.loadMoreFailed || state.paused) {
                            item(key = "footer", contentType = "footer") {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    when {
                                        state.loadMoreFailed -> TextButton(stringResource(UiR.string.common_retry), onRetryMore)
                                        state.paused -> TextButton(stringResource(R.string.mail_load_more), onLoadMore)
                                        else -> InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 24.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    ThreadActionSheet(sheetFor, state.filter, context, nav, texts, rowCallbacks, onDismiss = { sheetFor = null })
}

private const val FADE_OUT_MILLIS = 140

/** In place of rows: loading, an error, or that there is nothing. "Nothing" only once the server has no more pages. */
@Composable
private fun EmptyList(state: ThreadListState, onRetry: () -> Unit, onLoadMore: () -> Unit, onRetryMore: () -> Unit) {
    when {
        state.phase == ListPhase.Loading -> if (state.lookedUp) LoadingState()

        state.phase == ListPhase.Failed -> ErrorState(
            state.error?.userMessage() ?: stringResource(UiR.string.common_error_unknown),
            onRetry,
        )

        state.loadMoreFailed -> ErrorState(stringResource(UiR.string.common_error_network), onRetryMore)

        state.paused ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                TextButton(stringResource(R.string.mail_load_more), onLoadMore)
            }

        // More to read: the pages so far held nothing for this list.
        state.nextCursor != null || !state.settled -> LoadingState()

        else ->
            EmptyState(
                stringResource(
                    when {
                        state.unreadOnly -> R.string.mail_no_unread
                        !state.filter.query.isNullOrBlank() -> R.string.mail_no_matches
                        else -> R.string.mail_empty
                    },
                ),
            )
    }
}

@Composable
private fun rememberSelectMode(selecting: Boolean): SelectMode {
    val on = rememberUpdatedState(selecting)
    val progress = animateFloatAsState(if (selecting) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 500f), label = "select")
    return remember(on, progress) { SelectMode(on, progress) }
}

@Composable
private fun rememberRowStyle(state: ThreadListState, context: ListContext, nav: MailNav, texts: RowTexts): RowStyle {
    val showSource = nav.multiAccount && !context.scopedToSingle
    val filter = state.filter
    val tab = state.tab
    val names = remember(nav) { rowNames(nav) }
    val chevron = rememberVectorPainter(DamailIcons.ChevronRight)
    return remember(texts, names, chevron, showSource, filter.query, tab, context) {
        RowStyle(
            texts = texts,
            names = names,
            showSource = showSource,
            hiddenCategories = tab.own?.categories.orEmpty() + listOfNotNull(categoryOfQuery(filter.query)),
            swipe = SwipeSpec(hasStart = true, endCount = if (context.inTrash) 2 else 3, endCommits = !context.inTrash),
            // Trash has no swipe to delete: what happens there is for good and is confirmed (action sheet, multi-select).
            swipeAway =
            when {
                context.inTrash -> null
                context.canArchive -> RowAction.Archive
                else -> RowAction.Trash
            },
            chevron = chevron,
        )
    }
}

/**
 * Asks for the next page as the end comes near. A list that paused ([ThreadListState.paused]) goes on when the user
 * scrolls at its end: once per drag.
 */
@Composable
private fun LoadMoreNearEnd(listState: LazyListState, state: State<ThreadListState>, onLoadMore: () -> Unit) {
    val load = rememberUpdatedState(onLoadMore)
    LaunchedEffect(listState) {
        fun nearEnd(): Boolean {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            return last >= state.value.items.size - LOAD_AHEAD
        }
        launch {
            listState.interactionSource.interactions.filterIsInstance<DragInteraction.Start>().collectLatest {
                snapshotFlow { state.value.paused && nearEnd() }.first { it }
                load.value()
            }
        }
        // The cursor, not a flag: when a page arrives between two frames, the next one is still a change.
        snapshotFlow { state.value.nextCursor.takeIf { state.value.loadsMoreByItself && nearEnd() } }
            .distinctUntilChanged()
            .filterNotNull()
            .collect { load.value() }
    }
}

/**
 * New mail arriving while the list sits at the top must show up there. A lazy list keeps its first
 * visible row anchored by key, so rows inserted above it would push the view down by themselves, and
 * because that is not a user scroll the large title stays expanded over them. Remember the top row
 * while the user is at the top and jump back when it has been pushed down without a gesture.
 */
@Composable
private fun StayAtTopOnNewMail(state: LazyListState) {
    LaunchedEffect(state) {
        var pinned: Any? = null
        snapshotFlow { state.layoutInfo }.collect { info ->
            val atTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
            when {
                state.isScrollInProgress -> pinned = null

                atTop -> pinned = info.visibleItemsInfo.firstOrNull()?.key

                pinned != null -> {
                    // Rows landed above the one that was on top (it is no longer item 0): back to the top.
                    val index = info.visibleItemsInfo.firstOrNull { it.key == pinned }?.index
                    if (index != null && index > 0) state.scrollToItem(0) else pinned = null
                }
            }
        }
    }
}

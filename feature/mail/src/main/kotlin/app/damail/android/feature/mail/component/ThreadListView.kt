package app.damail.android.feature.mail.component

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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.list.ListContext
import app.damail.android.feature.mail.list.ListPhase
import app.damail.android.feature.mail.list.RowAction
import app.damail.android.feature.mail.list.ThreadListState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** How many rows before the end the next page is requested. */
private const val LOAD_AHEAD = 8

private val ArchiveColor = Color(0xFF2E9E5B)
private val DeleteColor = Color(0xFFE5484D)

/**
 * The scrolling list of conversations with pull-to-refresh, paging and the empty/loading/error
 * states (shown as a list item so the list stays pull-able). Rows are keyed by thread id and share
 * one content type; selection reaches the rows through [selection] only.
 */
@Composable
internal fun ThreadListView(
    state: ThreadListState,
    context: ListContext,
    nav: MailNav,
    selection: State<Set<String>>,
    contentPadding: PaddingValues,
    rowCallbacks: RowCallbacks,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onRetryMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val texts = rememberRowTexts()
    val swipe = rememberSwipeConfig(context)
    val showSource = nav.multiAccount && !context.scopedToSingle
    val emptyText =
        stringResource(
            when {
                state.unreadOnly -> R.string.mail_no_unread
                !state.filter.query.isNullOrBlank() -> R.string.mail_no_matches
                else -> R.string.mail_empty
            },
        )
    // A different list starts at the top, with its own scroll position.
    key(state.filter, state.unreadOnly) {
        val listState = rememberLazyListState()
        ScrollToTopOnTabReselect(listState)
        StayAtTopOnNewMail(listState)
        val current = rememberUpdatedState(state)
        LaunchedEffect(listState) {
            snapshotFlow {
                val s = current.value
                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                s.phase == ListPhase.Ready && s.nextCursor != null && !s.loadingMore && !s.loadMoreFailed &&
                    last >= s.items.size - LOAD_AHEAD
            }.distinctUntilChanged().filter { it }.collect { onLoadMore() }
        }
        PullToRefresh(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            contentPadding = contentPadding,
            modifier = modifier.fillMaxSize(),
        ) {
            LazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
                if (state.items.isEmpty()) {
                    item(key = "state", contentType = "state") {
                        Box(Modifier.fillParentMaxSize()) {
                            when (state.phase) {
                                ListPhase.Loading -> LoadingState()

                                ListPhase.Failed -> ErrorState(
                                    state.error?.userMessage() ?: stringResource(UiR.string.common_error_unknown),
                                    onRetry,
                                )

                                ListPhase.Ready -> EmptyState(emptyText)
                            }
                        }
                    }
                } else {
                    items(state.items, key = { it.threadId }, contentType = { "thread" }) { thread ->
                        ThreadRow(
                            thread = thread,
                            texts = texts,
                            nav = nav,
                            showSource = showSource,
                            selection = selection,
                            swipe = swipe,
                            callbacks = rowCallbacks,
                        )
                    }
                    if (state.loadingMore || state.loadMoreFailed) {
                        item(key = "footer", contentType = "footer") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                if (state.loadMoreFailed) {
                                    TextButton(text = stringResource(UiR.string.common_retry), onClick = onRetryMore)
                                } else {
                                    InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 24.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Swipe right archives (or moves junk back to the inbox), swipe left deletes; nothing in Trash. */
@Composable
private fun rememberSwipeConfig(context: ListContext): SwipeConfig {
    val archiveIcon = DamailIcons.Archive
    val inboxIcon = DamailIcons.MoveToInbox
    val deleteIcon = DamailIcons.Delete
    return remember(context.canArchive, context.inJunk, context.inTrash, archiveIcon, inboxIcon, deleteIcon) {
        val archive = SwipeSpec(archiveIcon, ArchiveColor)
        val inbox = SwipeSpec(inboxIcon, ArchiveColor)
        val delete = SwipeSpec(deleteIcon, DeleteColor)
        when {
            context.inTrash -> SwipeConfig(null, null, null, null)
            context.inJunk -> SwipeConfig(inbox, RowAction.Inbox, delete, RowAction.Trash)
            context.canArchive -> SwipeConfig(archive, RowAction.Archive, delete, RowAction.Trash)
            else -> SwipeConfig(null, null, delete, RowAction.Trash)
        }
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

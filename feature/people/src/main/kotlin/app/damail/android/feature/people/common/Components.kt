package app.damail.android.feature.people.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.people.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** List padding: the scaffold's insets plus a little air above the first and below the last item. */
internal fun PaddingValues.listPadding(direction: LayoutDirection, top: Dp = 0.dp, bottom: Dp = 16.dp) = PaddingValues(
    start = calculateStartPadding(direction),
    top = calculateTopPadding() + top,
    end = calculateEndPadding(direction),
    bottom = calculateBottomPadding() + bottom,
)

@Composable
internal fun rememberListPadding(padding: PaddingValues): PaddingValues {
    val direction = LocalLayoutDirection.current
    return remember(padding, direction) { padding.listPadding(direction) }
}

/** `onOpen(route)` for screens that only navigate. */
@Composable
internal fun rememberOpen(): (Route) -> Unit {
    val navigator = LocalNavigator.current
    return remember(navigator) { { route: Route -> navigator.push(route) } }
}

@Composable
internal fun rememberSnackbarState(): SnackbarHostState = remember { SnackbarHostState() }

/** Page body with a snackbar host above its bottom padding (PageScaffold has no snackbar slot of its own). */
@Composable
internal fun WithSnackbar(state: SnackbarHostState, padding: PaddingValues, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        SnackbarHost(
            state,
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = padding.calculateBottomPadding()),
        )
    }
}

/** Loading indicator for one block inside a scrolling list (the full-screen one needs bounded height). */
@Composable
internal fun InlineLoading(modifier: Modifier = Modifier, height: Dp = 240.dp) {
    Box(modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary)
    }
}

/** One-sentence error with a retry button for one block inside a scrolling list. */
@Composable
internal fun InlineError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
        TextButton(text = stringResource(UiR.string.common_retry), onClick = onRetry)
    }
}

/** A failed refresh behind rows that are already on screen: one line and a retry. */
@Composable
internal fun ErrorLine(message: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, color = MiuixTheme.colorScheme.error)
        Text(
            stringResource(UiR.string.common_retry),
            Modifier.clickable(role = Role.Button, onClick = onRetry).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
            fontSize = 16.sp,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

/** Loads the next page when the last rows come into view. */
@Composable
internal fun LoadMoreAtEnd(listState: LazyListState, hasMore: Boolean, onLoadMore: () -> Unit) {
    LaunchedEffect(listState, hasMore) {
        if (!hasMore) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.let { info -> (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6 } }
            .distinctUntilChanged()
            .filter { it }
            .collect { onLoadMore() }
    }
}

/** One short line for an empty list. */
@Composable
internal fun InlineEmpty(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

/**
 * Collects one-off [events] and shows [text] of each in the snackbar; [onEvent] sees every event first.
 * ([text] is composable because error messages are resolved from resources.)
 */
@Composable
internal fun <T : Any> EventSnackbar(
    events: Flow<T>,
    snackbars: SnackbarHostState,
    text: @Composable (T) -> String?,
    onEvent: (T) -> Unit = {},
) {
    var latest by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(events) { events.collect { latest = it } }
    val event = latest
    val message = event?.let { text(it) }
    LaunchedEffect(event) {
        if (event != null) {
            onEvent(event)
            if (message != null) snackbars.showSnackbar(message)
        }
    }
}

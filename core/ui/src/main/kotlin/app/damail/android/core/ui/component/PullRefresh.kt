package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.damail.android.core.ui.R
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState

/** The indicator's words; miuix's own are English. */
@Composable
fun pullRefreshTexts(): List<String> = listOf(
    stringResource(R.string.common_pull_down),
    stringResource(R.string.common_pull_release),
    stringResource(R.string.common_pull_refreshing),
    stringResource(R.string.common_pull_done),
)

/**
 * Pull to refresh around a scrolling list. [onRefresh] runs in a coroutine; the indicator stays until it returns.
 * Background refreshes (opening the screen, live events, coming back to the app) do not show it.
 */
@Composable
fun PullRefresh(onRefresh: suspend () -> Unit, contentPadding: PaddingValues, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    PullToRefresh(
        isRefreshing = pulling,
        onRefresh = {
            if (!pulling) {
                pulling = true
                scope.launch {
                    try {
                        onRefresh()
                    } finally {
                        pulling = false
                    }
                }
            }
        },
        pullToRefreshState = rememberPullToRefreshState(),
        contentPadding = contentPadding,
        topAppBarScrollBehavior = LocalPageScrollBehavior.current,
        refreshTexts = pullRefreshTexts(),
        content = content,
    )
}

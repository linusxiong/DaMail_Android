package app.damail.android.core.ui.navigation

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Taps on the bottom tab that is already selected. `MainScreen` provides one per tab page; pushed
 * pages (and tests) get the empty default, so a list shared with them (e.g. the thread list in
 * search) only reacts on its tab root.
 */
val LocalTabReselect = staticCompositionLocalOf<Flow<Unit>> { emptyFlow() }

/** Rows above which the list first jumps closer before animating, so a long list does not scroll for seconds. */
private const val JUMP_AFTER = 20
private const val JUMP_TO = 8

/** Scrolls [state] back to the first item whenever the user re-taps this page's tab. */
@Composable
fun ScrollToTopOnTabReselect(state: LazyListState) {
    val reselect = LocalTabReselect.current
    LaunchedEffect(reselect, state) {
        reselect.collect {
            if (state.firstVisibleItemIndex > JUMP_AFTER) state.scrollToItem(JUMP_TO)
            state.animateScrollToItem(0)
        }
    }
}

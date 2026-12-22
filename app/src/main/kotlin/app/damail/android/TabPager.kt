package app.damail.android

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.damail.android.core.ui.navigation.MainTab
import top.yukonga.miuix.kmp.utils.springAnimateToPage

/**
 * Keeps [pagerState] on [tab], the selection held by the navigator (deep links, notifications and the
 * tab bar all go through it, so it stays the single source of truth). A change animates with miuix's
 * spring, like KernelSU's tab switch; the first run only jumps (a pager state restored from an older
 * selection, or one that is already there, must not animate on entering the screen).
 *
 * A newer selection cancels the running animation (the effect restarts) and continues from wherever
 * the pager is, so tapping through tabs quickly never queues animations or snaps.
 */
@Composable
internal fun FollowSelectedTab(pagerState: PagerState, tab: MainTab) {
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(pagerState, tab) {
        val target = tab.ordinal
        val atRest = pagerState.currentPage == target && pagerState.currentPageOffsetFraction == 0f
        val initial = first[0]
        first[0] = false
        when {
            atRest -> Unit
            initial -> pagerState.scrollToPage(target)
            else -> pagerState.springAnimateToPage(target)
        }
    }
}

/**
 * How many pages beside the selected one are kept composed. All tabs stay alive (their state and scroll position survive a
 * switch), but each costs a slow frame to compose the first time, so the number grows by one whenever the screen is [quiet].
 */
@Composable
internal fun rememberPreloadedPages(max: Int, quiet: QuietTime): Int {
    var count by remember { mutableIntStateOf(0) }
    LaunchedEffect(max, quiet) {
        while (count < max) {
            quiet.await()
            count++
        }
    }
    return count
}

/**
 * [tabs], but not at once while other pages cover them: the app opens on the inbox above the tabs, and composing both makes the
 * first frame later. They follow when the screen is [quiet], or as soon as they are [revealed].
 */
@Composable
internal fun DeferredTabs(revealed: () -> Boolean, quiet: QuietTime, tabs: @Composable () -> Unit) {
    val visible by remember(revealed) { derivedStateOf(revealed) }
    var started by remember { mutableStateOf(false) }
    if (!started) {
        LaunchedEffect(visible) {
            if (!visible) quiet.await()
            started = true
        }
    }
    if (started || visible) tabs()
}

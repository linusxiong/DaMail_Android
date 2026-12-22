package app.damail.android.core.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavKey

/** Back stack operations plus the selected main tab. Screens get it from [LocalNavigator]. */
@Stable
class Navigator(val backStack: NavBackStack, initialTab: MainTab = MainTab.Mail, initialThreadOrder: List<String> = emptyList()) {
    var tab by mutableStateOf(initialTab)
        private set

    /**
     * Thread ids in the order of the list the open conversation came from, for the reader's previous / next buttons. The
     * list writes it when a row is opened; empty when a thread was opened from elsewhere.
     */
    var threadOrder: List<String> by mutableStateOf(initialThreadOrder)

    /** Pushes [route] unless the same value is already on the stack (double taps). */
    fun push(route: Route) {
        if (route !in backStack) backStack.add(route)
    }

    /** Replaces the top route (e.g. compose → sent thread). */
    fun replace(route: Route) {
        if (backStack.isNotEmpty()) backStack[backStack.lastIndex] = route else backStack.add(route)
    }

    fun pop() {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }

    /** Returns to the tabbed home and selects [tab]. */
    fun openTab(tab: MainTab) {
        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        this.tab = tab
    }

    fun selectTab(tab: MainTab) {
        this.tab = tab
    }

    private val reselectedTabs = MutableSharedFlow<MainTab>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Re-taps on the tab that is already selected ([LocalTabReselect]). */
    val reselections: SharedFlow<MainTab> = reselectedTabs

    /** A tap on the bottom bar: selects [tab], or asks it to scroll back to the top when it is already selected. */
    fun tapTab(tab: MainTab) {
        if (this.tab == tab) reselectedTabs.tryEmit(tab) else this.tab = tab
    }

    fun current(): NavKey? = backStack.lastOrNull()
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Navigator not provided") }

/** `onBack` for pushed pages. */
@androidx.compose.runtime.Composable
fun rememberPop(): () -> Unit {
    val navigator = LocalNavigator.current
    return androidx.compose.runtime.remember(navigator) { { navigator.pop() } }
}

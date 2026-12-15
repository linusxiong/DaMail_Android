package app.damail.android.core.ui.navigation

import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import top.yukonga.miuix.kmp.nav.core.NavKey

class NavigatorTapTabTest {
    @Test
    fun `tapping another tab selects it without a reselect`() = runTest(UnconfinedTestDispatcher()) {
        val navigator = Navigator(mutableStateListOf<NavKey>(Route.Main))
        val events = mutableListOf<MainTab>()
        val job = backgroundScope.async { navigator.reselections.collect { events += it } }
        navigator.tapTab(MainTab.Settings)
        assertEquals(MainTab.Settings, navigator.tab)
        assertEquals(emptyList<MainTab>(), events)
        job.cancel()
    }

    @Test
    fun `tapping the selected tab asks it to scroll to the top`() = runTest(UnconfinedTestDispatcher()) {
        val navigator = Navigator(mutableStateListOf<NavKey>(Route.Main), MainTab.Home)
        val next = backgroundScope.async { navigator.reselections.first() }
        navigator.tapTab(MainTab.Home)
        assertEquals(MainTab.Home, next.await())
        assertEquals(MainTab.Home, navigator.tab)
    }
}

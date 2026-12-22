package app.damail.android

import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import app.damail.android.core.ui.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import androidx.compose.ui.graphics.Color as ComposeColor

/** The upper page is see-through here, so what is drawn beneath it shows. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [32])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageTransitionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var view: View
    private lateinit var stack: NavBackStack
    private val left = mutableListOf<Route>()

    @Composable
    private fun Page(route: Route, color: ComposeColor) {
        Box(Modifier.fillMaxSize().background(color))
        DisposableEffect(Unit) { onDispose { left += route } }
    }

    private fun show(vararg routes: Route) {
        compose.setContent {
            view = LocalView.current
            stack = rememberNavBackStack(*routes)
            NavDisplay(backStack = stack, transition = PageTransition) {
                entry<Route.Main> { Page(it, ComposeColor.Red) }
                entry<Route.About> { Page(it, ComposeColor.Transparent) }
                entry<Route.Appearance> { Page(it, ComposeColor.Transparent) }
                entry<Route.Licenses> { Page(it, ComposeColor.Transparent) }
            }
        }
        compose.waitForIdle()
    }

    private fun pixel(): Int {
        val image = createBitmap(view.width, view.height)
        compose.runOnUiThread { view.draw(Canvas(image)) }
        return image[view.width / 8, view.height / 2]
    }

    @Test
    fun `a covered page is drawn only while the page above it moves`() {
        show(Route.Main, Route.About)
        assertEquals("nothing beneath the page at rest", Color.TRANSPARENT, pixel())

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { stack.removeAt(stack.lastIndex) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        assertNotEquals("the page is revealed while the upper one leaves", Color.TRANSPARENT, pixel())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(Color.RED, pixel())

        compose.runOnUiThread { stack.add(Route.About) }
        compose.waitForIdle()
        assertEquals(Color.TRANSPARENT, pixel())
    }

    @Test
    fun `the pages below stay composed while others open and close above them`() {
        show(Route.Main, Route.About)
        for (route in listOf(Route.Appearance, Route.Licenses)) {
            compose.runOnUiThread { stack.add(route) }
            compose.waitForIdle()
        }
        assertEquals(emptyList<Route>(), left)
        repeat(3) {
            compose.runOnUiThread { stack.removeAt(stack.lastIndex) }
            compose.waitForIdle()
        }
        assertEquals(listOf(Route.Licenses, Route.Appearance, Route.About), left)
    }
}

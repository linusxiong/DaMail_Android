package app.damail.android.core.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import app.damail.android.core.ui.theme.DamailTheme
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
class SenderAvatarTest {
    @get:Rule val compose = createComposeRule()

    private var online = true

    @Before
    fun fakeIcons() {
        val icons =
            Interceptor { chain ->
                if (online) {
                    SuccessResult(ColorImage(width = 8, height = 8), chain.request, DataSource.MEMORY)
                } else {
                    ErrorResult(null, chain.request, IOException())
                }
            }
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext()).components { add(icons) }.build())
    }

    @After
    fun reset() = SingletonImageLoader.reset()

    private var rows by mutableStateOf(1)

    private fun show(address: String?) = compose.setContent {
        DamailTheme { Column { repeat(rows) { SenderAvatar("Zoe", address) } } }
    }

    private fun letters() = compose.onAllNodesWithText("Z").fetchSemanticsNodes().size

    @Test
    fun `an icon that was shown before is not preceded by the letter`() {
        show("zoe@shown.example.com")
        compose.waitForIdle()
        assertEquals("the icon replaces the letter", 0, letters())

        compose.mainClock.autoAdvance = false
        rows = 2
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0, letters())
    }

    @Test
    fun `a sender without an address keeps the letter`() {
        show(address = null)
        compose.waitForIdle()
        assertEquals(1, letters())
    }

    @Test
    fun `the letter comes back when a known icon cannot be loaded`() {
        show("zoe@offline.example.com")
        compose.waitForIdle()
        assertEquals(0, letters())
        online = false
        rows = 2
        compose.waitForIdle()
        assertEquals(1, letters())
    }
}

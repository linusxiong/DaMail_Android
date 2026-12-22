package app.damail.android.feature.reader.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BodyHeightTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `the first time a body takes the reserved room until it is laid out`() {
        val height = BodyHeight()
        assertEquals(900, height.resolve(0, complete = false, reserve = 900))
        // Its own height from then on, shorter or taller.
        assertEquals(300, height.resolve(300, complete = false, reserve = 900))
        assertEquals(1_200, height.resolve(1_200, complete = false, reserve = 900))
    }

    @Test fun `a body that loads again keeps its height until it is complete`() {
        val height = BodyHeight(known = 2_000)
        assertEquals(2_000, height.resolve(0, complete = false, reserve = 900))
        assertEquals(2_000, height.resolve(400, complete = false, reserve = 900))
        assertEquals(2_100, height.resolve(2_100, complete = false, reserve = 900))
        // Loaded, but the view has not been measured since.
        assertEquals(2_100, height.resolve(0, complete = true, reserve = 900))
        assertEquals(1_500, height.resolve(1_500, complete = true, reserve = 900))
        assertEquals(1_500, height.known)
    }

    /** What happens when the page is built again: everything else is there at once, the WebView has no height yet. */
    @Test fun `a page that is built again keeps its scroll position while the body is loading`() {
        val laidOut = mutableStateOf(true)
        lateinit var scroll: ScrollState
        val tester = StateRestorationTester(compose)
        tester.setContent {
            scroll = rememberScrollState()
            val height = rememberSaveable(saver = BodyHeight.Saver) { BodyHeight() }
            Column(Modifier.size(300.dp).verticalScroll(scroll)) {
                Spacer(Modifier.height(100.dp))
                Column(Modifier.fillMaxWidth().holdHeight(height, complete = laidOut.value, reserve = 96)) {
                    if (laidOut.value) Box(Modifier.fillMaxWidth().height(3_000.dp))
                }
            }
        }
        compose.runOnIdle { scroll.dispatchRawDelta(2_000f) }
        compose.waitForIdle()
        val before = scroll.value
        assertTrue(before > 0)

        compose.runOnIdle { laidOut.value = false }
        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(before, scroll.value)

        compose.runOnIdle { laidOut.value = true }
        compose.waitForIdle()
        assertEquals(before, scroll.value)
    }
}

package app.damail.android.feature.home

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.home.common.SegmentedControl
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SegmentedControlTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a tap moves the selection and the segments are tall enough to hit`() {
        var selected by mutableIntStateOf(1)
        compose.setContent {
            DamailTheme {
                SegmentedControl(listOf("Week", "Month", "Year"), selected, { selected = it }, Modifier.padding(16.dp))
            }
        }
        compose.onNodeWithText("Month").assertIsSelected()
        compose.onNodeWithText("Year").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Year").assertIsSelected()
        compose.onNodeWithText("Month").assertIsNotSelected()
    }
}

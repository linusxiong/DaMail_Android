package app.damail.android.feature.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.model.Report
import app.damail.android.core.network.DamailJson
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.feature.home.reports.ReportDetailContent
import app.damail.android.feature.home.reports.ReportDetailUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavBackStack

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi")
class ReportDetailScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a report is deleted after a yes, also when the screen was turned meanwhile`() {
        val state = ReportDetailUiState(DamailJson.decodeFromString(Report.serializer(), Fixtures.report(3)), refreshing = false)
        var deletes = 0
        val restoring = StateRestorationTester(compose)
        restoring.setContent {
            CompositionLocalProvider(LocalNavigator provides Navigator(NavBackStack().also { it.add(Route.Main) })) {
                DamailTheme(dynamicColor = false) {
                    Scaffold { ReportDetailContent(state, onRefresh = {}, onRetry = {}, { deletes++ }, onErrorShown = {}, onOpen = {}) }
                }
            }
        }
        compose.onNodeWithContentDescription("Delete report").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete this report?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete this report?").assertDoesNotExist()
        assertEquals(0, deletes)

        compose.onNodeWithContentDescription("Delete report").performClick()
        compose.waitForIdle()
        restoring.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Delete this report?").assertIsDisplayed()
        assertEquals(0, deletes)
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        assertEquals(1, deletes)
    }
}

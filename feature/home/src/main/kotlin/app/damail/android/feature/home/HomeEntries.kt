package app.damail.android.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.home.analytics.AnalyticsScreen
import app.damail.android.feature.home.overview.OverviewTab
import app.damail.android.feature.home.reports.ReportDetailScreen
import app.damail.android.feature.home.reports.ReportsScreen
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder

/** Overview tab root. */
@Composable
fun HomeTab(bottomInset: Dp) {
    OverviewTab(bottomInset)
}

fun NavEntryBuilder.homeEntries() {
    entry<Route.Analytics> { AnalyticsScreen() }
    entry<Route.Reports> { ReportsScreen() }
    entry<Route.Report> { ReportDetailScreen(it.id) }
}

package app.damail.android.feature.home

import app.damail.android.core.model.AnalyticsPoint
import app.damail.android.feature.home.analytics.ChartData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class ChartDataTest {
    @Test
    fun heatmapGridStartsOnMondayAndEndsOnSunday() {
        // Server rows: index 0 = Sunday, 1 = Monday; each cell holds the weekday number so rows can be told apart.
        val server = List(7) { day -> List(24) { day * 100 + it } }
        val grid = ChartData.heatmapGrid(server)
        assertEquals(7, grid.size)
        assertEquals(100, grid.first()[0])
        assertEquals(623, grid[5][23])
        assertEquals(0, grid.last()[0])
        assertEquals(23, grid.last()[23])
    }

    @Test
    fun heatmapGridPadsMissingRowsAndHours() {
        val grid = ChartData.heatmapGrid(listOf(listOf(1, 2), emptyList(), listOf(5)))
        assertEquals(7, grid.size)
        assertEquals(24, grid[0].size)
        assertArrayEquals(IntArray(24), grid[0]) // Monday has no data
        assertEquals(5, grid[1][0]) // Tuesday
        assertEquals(1, grid[6][0]) // Sunday
        assertEquals(0, grid[6][5])
    }

    @Test
    fun heatLevelScalesWithMaxAndKeepsZeroEmpty() {
        assertEquals(0, ChartData.heatLevel(0, 10, 5))
        assertEquals(1, ChartData.heatLevel(1, 100, 5))
        assertEquals(3, ChartData.heatLevel(5, 10, 5))
        assertEquals(5, ChartData.heatLevel(10, 10, 5))
        assertEquals(0, ChartData.heatLevel(3, 0, 5))
    }

    @Test
    fun heatMaxOfEmptyGridIsZero() {
        assertEquals(0, ChartData.heatMax(emptyList()))
        assertEquals(7, ChartData.heatMax(listOf(intArrayOf(1, 7), intArrayOf(3))))
    }

    @Test
    fun weekOfDailyPointsIsLabelledByWeekday() {
        val points = listOf("2026-12-07", "2026-12-08", "2026-12-09").map { AnalyticsPoint(it) }
        assertEquals(listOf("Mon", "Tue", "Wed"), ChartData.trendLabels(points, "day", Locale.US))
    }

    @Test
    fun longerRangesAreLabelledByMonthAndDay() {
        val points = (1..10).map { AnalyticsPoint("2026-12-%02d".format(it)) }
        assertEquals("12/1", ChartData.trendLabels(points, "day", Locale.US).first())
        assertEquals("12/10", ChartData.trendLabels(points, "day", Locale.US).last())
        // Weekly buckets never use weekday names, even with few points.
        val weeks = listOf(AnalyticsPoint("2026-12-07"), AnalyticsPoint("2026-12-14"))
        assertEquals(listOf("12/7", "12/14"), ChartData.trendLabels(weeks, "week", Locale.US))
    }

    @Test
    fun unparsableDatesFallBackToTheRawText() {
        assertEquals(listOf("soon"), ChartData.trendLabels(listOf(AnalyticsPoint("soon")), "day", Locale.US))
    }

    @Test
    fun labelStepKeepsAboutSixLabels() {
        assertEquals(1, ChartData.labelStep(6))
        assertEquals(2, ChartData.labelStep(7))
        assertEquals(5, ChartData.labelStep(30))
        assertEquals(15, ChartData.labelStep(90))
    }

    @Test
    fun replyRateAndDailyAverage() {
        assertEquals(0, ChartData.replyRate(0, 0))
        assertEquals(33, ChartData.replyRate(3, 1))
        assertEquals(100, ChartData.replyRate(2, 2))
        assertEquals(1.4, ChartData.dailyAverage(10, 7), 0.0001)
        assertEquals(0.0, ChartData.dailyAverage(10, 0), 0.0)
    }

    @Test
    fun weekdayNamesFollowServerNumbering() {
        assertEquals("Sun", ChartData.weekdayName(0, Locale.US))
        assertEquals("Mon", ChartData.weekdayName(1, Locale.US))
        assertEquals("Sat", ChartData.weekdayName(6, Locale.US))
        assertEquals("Mon", ChartData.weekdayName(ChartData.weekdayOfRow(0), Locale.US))
        assertEquals("Sun", ChartData.weekdayName(ChartData.weekdayOfRow(6), Locale.US))
    }

    @Test
    fun `the value axis ends on a round multiple of four that holds the highest value`() {
        assertEquals(listOf(4, 4, 8, 20, 40, 80, 80, 200, 4000), listOf(0, 4, 5, 9, 21, 63, 80, 81, 2001).map(ChartData::axisMax))
    }
}

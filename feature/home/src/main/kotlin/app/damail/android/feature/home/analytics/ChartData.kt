package app.damail.android.feature.home.analytics

import app.damail.android.core.model.AnalyticsPoint
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil

/** Pure shaping of analytics responses for the charts (no Compose, so it can be unit tested). */
internal object ChartData {
    const val HOURS = 24

    /** Server weekday numbers (0 = Sunday) in the order the heatmap shows them: Monday first. */
    val DisplayWeekdays: List<Int> = listOf(1, 2, 3, 4, 5, 6, 0)

    /** Days of the server heatmap `[0 = Sunday][hour]` as rows Monday..Sunday; missing rows or hours are zero. */
    fun heatmapGrid(heatmap: List<List<Int>>): List<IntArray> = DisplayWeekdays.map { day ->
        val row = heatmap.getOrNull(day).orEmpty()
        IntArray(HOURS) { hour -> row.getOrNull(hour) ?: 0 }
    }

    fun heatMax(grid: List<IntArray>): Int = grid.maxOfOrNull { it.maxOrNull() ?: 0 } ?: 0

    /** 0 for no mail, otherwise 1..[levels] in proportion to [max]. */
    fun heatLevel(value: Int, max: Int, levels: Int): Int {
        if (value <= 0 || max <= 0) return 0
        return ceil(value.toDouble() * levels / max).toInt().coerceIn(1, levels)
    }

    /** Weekday number (0 = Sunday) of the row at [rowIndex] of [heatmapGrid]. */
    fun weekdayOfRow(rowIndex: Int): Int = DisplayWeekdays[rowIndex]

    fun weekdayName(day: Int, locale: Locale): String {
        val dow = if (day == 0) DayOfWeek.SUNDAY else DayOfWeek.of(day)
        return dow.getDisplayName(TextStyle.SHORT, locale)
    }

    /**
     * X axis labels, one per point. A week of daily points is labelled by weekday, everything else by `M/d`
     * (weekly buckets show the first day of the week).
     */
    fun trendLabels(points: List<AnalyticsPoint>, bucket: String, locale: Locale): List<String> {
        val monthDay = DateTimeFormatter.ofPattern("M/d", locale)
        val byWeekday = bucket != "week" && points.size <= 7
        return points.map { point ->
            val date = runCatching { LocalDate.parse(point.date.take(10)) }.getOrNull()
            when {
                date == null -> point.date
                byWeekday -> date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                else -> date.format(monthDay)
            }
        }
    }

    /** How many points apart axis labels should be so that about [maxLabels] fit. */
    fun labelStep(count: Int, maxLabels: Int = 6): Int = if (count <= maxLabels) 1 else ceil(count.toDouble() / maxLabels).toInt()

    /** Top of a value axis with [AXIS_STEPS] equal steps: the smallest one that holds [max] with round whole numbers as labels. */
    fun axisMax(max: Int): Int {
        val needed = ceil(max.coerceAtLeast(1).toDouble() / AXIS_STEPS).toInt()
        var unit = 1
        while (true) {
            for (factor in intArrayOf(1, 2, 5)) if (factor * unit >= needed) return factor * unit * AXIS_STEPS
            unit *= 10
        }
    }

    const val AXIS_STEPS = 4

    /** Share of mail that needed a reply and got one, in percent; 0 when nothing needed a reply. */
    fun replyRate(needsReply: Int, replied: Int): Int = if (needsReply <= 0) 0 else Math.round(replied * 100f / needsReply)

    /** Mail per day, one decimal. */
    fun dailyAverage(received: Int, days: Int): Double = if (days <= 0) 0.0 else Math.round(received * 10.0 / days) / 10.0
}

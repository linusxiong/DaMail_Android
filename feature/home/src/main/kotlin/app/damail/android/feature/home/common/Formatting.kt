package app.damail.android.feature.home.common

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Part of the day, same boundaries as the web client's greeting. */
internal enum class DayPart { LateNight, Morning, Noon, Afternoon, Evening }

internal fun dayPartOf(hour: Int): DayPart = when {
    hour < 6 -> DayPart.LateNight
    hour < 11 -> DayPart.Morning
    hour < 13 -> DayPart.Noon
    hour < 18 -> DayPart.Afternoon
    else -> DayPart.Evening
}

/** "Monday, December 14" / "12月14日 星期一". */
internal fun dateLine(date: LocalDate, locale: Locale = Locale.getDefault()): String {
    val pattern = if (locale.language == "zh") "M月d日 EEEE" else "EEEE, MMMM d"
    return date.format(DateTimeFormatter.ofPattern(pattern, locale))
}

/** "Dec 14" / "12月14日" for a `YYYY-MM-DD` day; the input is returned unchanged when it does not parse. */
internal fun shortDay(day: String, locale: Locale = Locale.getDefault()): String {
    val date = runCatching { LocalDate.parse(day.take(10)) }.getOrNull() ?: return day
    val pattern = if (locale.language == "zh") "M月d日" else "MMM d"
    return date.format(DateTimeFormatter.ofPattern(pattern, locale))
}

private fun dayOf(day: String?): LocalDate? = day?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

/** The `YYYY-MM-DD` day [due] is over; unknown days are not. */
internal fun isPast(due: String?, today: LocalDate): Boolean = dayOf(due)?.isBefore(today) == true

/** Due within the next two days, or overdue. */
internal fun isSoon(due: String?, today: LocalDate): Boolean = dayOf(due)?.isBefore(today.plusDays(3)) == true

/** Change of a count against the previous period. */
internal sealed interface Delta {
    data object Flat : Delta

    /** [percent] is null when the previous period had nothing to compare to. */
    data class Up(val amount: Int, val percent: Int?) : Delta

    data class Down(val amount: Int, val percent: Int?) : Delta
}

internal fun deltaOf(value: Int, previous: Int): Delta {
    val diff = value - previous
    if (diff == 0) return Delta.Flat
    val percent = if (previous > 0) (abs(diff) * 100f / previous).roundToInt() else null
    return if (diff > 0) Delta.Up(diff, percent) else Delta.Down(-diff, percent)
}

private val BulletPrefix = Regex("^[-*•]\\s+")

/**
 * Plain-text form of an AI brief: lines trimmed, runs of blank lines collapsed to one, and list markers
 * (`-`, `*`, `•`) turned into a bullet. The text is otherwise shown as the model wrote it.
 */
internal fun summaryDisplay(text: String): String {
    val out = ArrayList<String>()
    for (raw in text.lines()) {
        val line = raw.trim()
        if (line.isEmpty()) {
            if (out.isNotEmpty() && out.last().isNotEmpty()) out += ""
        } else {
            out += BulletPrefix.replace(line, "• ")
        }
    }
    while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.lastIndex)
    return out.joinToString("\n")
}

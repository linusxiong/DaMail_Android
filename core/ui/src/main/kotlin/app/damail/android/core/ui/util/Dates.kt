package app.damail.android.core.ui.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Date formatting shared by all lists, following the device locale. */
object Dates {
    fun parse(iso: String?): ZonedDateTime? = iso?.let { runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()) }.getOrNull() }

    /** List style: time today, short date this year, full short date otherwise. */
    fun short(iso: String?, locale: Locale = Locale.getDefault(), today: LocalDate = LocalDate.now()): String {
        val t = parse(iso) ?: return ""
        val day = t.toLocalDate()
        val pattern =
            when {
                day == today -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
                day.year == today.year -> DateTimeFormatter.ofPattern(if (locale.language == "zh") "M月d日" else "MMM d", locale)
                else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
            }
        return t.format(pattern.withLocale(locale))
    }

    /** Detail style: date and time. */
    fun full(iso: String?, locale: Locale = Locale.getDefault()): String {
        val t = parse(iso) ?: return ""
        return t.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale))
    }
}

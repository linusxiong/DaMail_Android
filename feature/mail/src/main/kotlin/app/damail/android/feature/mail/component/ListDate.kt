package app.damail.android.feature.mail.component

import app.damail.android.core.ui.util.Dates
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Date of a row as Mail writes it: the time today, "Yesterday", the weekday for the rest of a week, then the date. */
internal fun listDate(iso: String, yesterday: String, locale: Locale = Locale.getDefault(), today: LocalDate = LocalDate.now()): String {
    val day = Dates.parse(iso)?.toLocalDate() ?: return ""
    return when (ChronoUnit.DAYS.between(day, today)) {
        1L -> yesterday
        in 2L..6L -> day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        else -> Dates.short(iso, locale, today)
    }
}

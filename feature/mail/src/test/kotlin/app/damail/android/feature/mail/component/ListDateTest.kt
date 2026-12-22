package app.damail.android.feature.mail.component

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class ListDateTest {
    private val today = LocalDate.of(2026, 12, 14) // a Monday

    private fun date(day: LocalDate, locale: Locale = Locale.ENGLISH): String {
        val iso = LocalDateTime.of(day, java.time.LocalTime.of(9, 5)).atZone(ZoneId.systemDefault()).toInstant().toString()
        return listDate(iso, "Yesterday", locale, today)
    }

    @Test
    fun `today is a time, then yesterday, then weekdays, then dates`() {
        assertEquals("Yesterday", date(today.minusDays(1)))
        assertEquals("Saturday", date(today.minusDays(2)))
        assertEquals("Tuesday", date(today.minusDays(6)))
        assertEquals("星期六", date(today.minusDays(2), Locale.SIMPLIFIED_CHINESE))
        assert("9:05" in date(today)) { date(today) }
        assert("7" in date(today.minusDays(7))) { date(today.minusDays(7)) } // no weekday: it would mean today's
    }

    @Test
    fun `a clock behind the server and broken dates do no harm`() {
        assert("Yesterday" != date(today.plusDays(1)))
        assertEquals("", listDate("", "Yesterday"))
    }
}

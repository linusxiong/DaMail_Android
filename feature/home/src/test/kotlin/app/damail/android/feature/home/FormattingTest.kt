package app.damail.android.feature.home

import app.damail.android.feature.home.analytics.deltaText
import app.damail.android.feature.home.common.DayPart
import app.damail.android.feature.home.common.Delta
import app.damail.android.feature.home.common.dateLine
import app.damail.android.feature.home.common.dayPartOf
import app.damail.android.feature.home.common.deltaOf
import app.damail.android.feature.home.common.isPast
import app.damail.android.feature.home.common.isSoon
import app.damail.android.feature.home.common.shortDay
import app.damail.android.feature.home.common.summaryDisplay
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class FormattingTest {
    @Test
    fun dayPartsFollowTheWebBoundaries() {
        assertEquals(DayPart.LateNight, dayPartOf(5))
        assertEquals(DayPart.Morning, dayPartOf(6))
        assertEquals(DayPart.Morning, dayPartOf(10))
        assertEquals(DayPart.Noon, dayPartOf(11))
        assertEquals(DayPart.Afternoon, dayPartOf(13))
        assertEquals(DayPart.Evening, dayPartOf(18))
    }

    @Test
    fun deltaAgainstPreviousPeriod() {
        assertEquals(Delta.Flat, deltaOf(5, 5))
        assertEquals(Delta.Up(5, 50), deltaOf(15, 10))
        assertEquals(Delta.Down(3, 30), deltaOf(7, 10))
        // Nothing to compare with: the amount is known, a percentage is not.
        assertEquals(Delta.Up(4, null), deltaOf(4, 0))
        assertEquals(Delta.Down(4, 100), deltaOf(0, 4))
    }

    @Test
    fun briefBulletsBecomeDotsAndBlankRunsCollapse() {
        val text = "  Quiet day.  \n\n\n- Two bills due\n* Reply to the landlord\n•  Done\n\n"
        assertEquals("Quiet day.\n\n• Two bills due\n• Reply to the landlord\n• Done", summaryDisplay(text))
    }

    @Test
    fun briefWithoutBulletsStaysAsWritten() {
        assertEquals("One paragraph, with - a dash.", summaryDisplay("One paragraph, with - a dash."))
        assertEquals("", summaryDisplay("  \n \n"))
    }

    @Test
    fun dateLineIsLocalized() {
        val monday = LocalDate.of(2026, 12, 14)
        assertEquals("Monday, December 14", dateLine(monday, Locale.US))
        assertEquals("12月14日 星期一", dateLine(monday, Locale.SIMPLIFIED_CHINESE))
    }

    @Test
    fun shortDayKeepsUnparsableInput() {
        assertEquals("Dec 14", shortDay("2026-12-14", Locale.US))
        assertEquals("12月14日", shortDay("2026-12-14T08:00:00Z", Locale.SIMPLIFIED_CHINESE))
        assertEquals("n/a", shortDay("n/a", Locale.US))
    }

    @Test
    fun deltaTextShowsAmountAndPercent() {
        val plain = { n: Int -> n.toString() }
        assertEquals("↑ 12 (30%)", deltaText(Delta.Up(12, 30), plain, "flat"))
        assertEquals("↓ 3", deltaText(Delta.Down(3, null), plain, "flat"))
        assertEquals("flat", deltaText(Delta.Flat, plain, "flat"))
    }

    @Test
    fun `a bill is soon within two days or overdue, and unknown dates are neither past nor soon`() {
        val today = LocalDate.of(2026, 12, 14)
        assertEquals(listOf(true, false, false), listOf("2026-12-13", "2026-12-14", "2026-12-20").map { isPast(it, today) })
        assertEquals(listOf(true, true, false), listOf("2026-12-13", "2026-12-16", "2026-12-17").map { isSoon(it, today) })
        assertEquals(listOf(false, false), listOf(isPast(null, today), isSoon("soon", today)))
    }
}

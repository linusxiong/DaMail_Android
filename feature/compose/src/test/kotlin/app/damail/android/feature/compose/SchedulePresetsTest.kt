package app.damail.android.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZonedDateTime

class SchedulePresetsTest {

    private fun at(text: String): ZonedDateTime = ZonedDateTime.parse("$text+08:00[Asia/Shanghai]")

    @Test
    fun `evening preset only appears while it is more than half an hour away`() {
        val morning = SchedulePresets.presets(at("2026-12-14T09:00:00"))
        assertEquals(PresetKind.TodayEvening, morning.first().kind)
        assertEquals(18, morning.first().at.hour)
        val late = SchedulePresets.presets(at("2026-12-14T17:45:00"))
        assertFalse(late.any { it.kind == PresetKind.TodayEvening })
    }

    @Test
    fun `tomorrow and next monday presets use fixed hours`() {
        val presets = SchedulePresets.presets(at("2026-12-14T09:00:00")).associateBy { it.kind }
        assertEquals(at("2026-12-15T08:00:00"), presets.getValue(PresetKind.TomorrowMorning).at)
        assertEquals(at("2026-12-15T14:00:00"), presets.getValue(PresetKind.TomorrowAfternoon).at)
        val monday = presets.getValue(PresetKind.NextMonday).at
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        assertEquals(at("2026-12-21T09:00:00"), monday)
    }

    @Test
    fun `next monday is never today even on a monday`() {
        val fromMonday = SchedulePresets.presets(at("2026-12-14T10:00:00")).first { it.kind == PresetKind.NextMonday }.at
        assertEquals(21, fromMonday.dayOfMonth)
        val fromThursday = SchedulePresets.presets(at("2026-12-17T10:00:00")).first { it.kind == PresetKind.NextMonday }.at
        assertEquals(21, fromThursday.dayOfMonth)
    }

    @Test
    fun `custom time must be after the minimum lead and within a year`() {
        val now = at("2026-12-14T10:00:00")
        assertFalse(SchedulePresets.isValid(now.plusSeconds(30), now))
        assertTrue(SchedulePresets.isValid(now.plusMinutes(5), now))
        assertFalse(SchedulePresets.isValid(now.plusYears(1).plusDays(1), now))
        assertEquals(at("2026-12-14T11:00:00"), SchedulePresets.defaultCustom(now))
    }

    @Test
    fun `a send more than a minute away counts as scheduled`() {
        val now = at("2026-12-14T10:00:00")
        assertFalse(SchedulePresets.isScheduled(now.plusSeconds(30), now))
        assertTrue(SchedulePresets.isScheduled(now.plusMinutes(2), now))
    }
}

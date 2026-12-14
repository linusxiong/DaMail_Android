package app.damail.android.feature.compose

import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** Quick choices in the schedule sheet; same four as the web client. */
internal enum class PresetKind { TodayEvening, TomorrowMorning, TomorrowAfternoon, NextMonday }

internal data class SchedulePreset(val kind: PresetKind, val at: ZonedDateTime)

internal object SchedulePresets {
    /** Earliest time a custom schedule may be set to; anything closer is just a normal send. */
    val MIN_LEAD: Duration = Duration.ofMinutes(1)

    /** A send further away than this is "scheduled" rather than the usual undo window. */
    val SCHEDULED_AFTER: Duration = Duration.ofSeconds(60)

    /** Today 18:00 (only while more than 30 minutes away), tomorrow 08:00 and 14:00, next Monday 09:00. */
    fun presets(now: ZonedDateTime): List<SchedulePreset> {
        val out = mutableListOf<SchedulePreset>()
        val evening = now.withHour(18).withMinute(0).withSecond(0).withNano(0)
        if (Duration.between(now, evening).toMinutes() > 30) out += SchedulePreset(PresetKind.TodayEvening, evening)
        val tomorrow = now.plusDays(1).withSecond(0).withNano(0)
        out += SchedulePreset(PresetKind.TomorrowMorning, tomorrow.withHour(8).withMinute(0))
        out += SchedulePreset(PresetKind.TomorrowAfternoon, tomorrow.withHour(14).withMinute(0))
        val monday = now.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).withHour(9).withMinute(0).withSecond(0).withNano(0)
        out += SchedulePreset(PresetKind.NextMonday, monday)
        return out
    }

    /** Default for the custom picker: the next full hour after now plus one. */
    fun defaultCustom(now: ZonedDateTime): ZonedDateTime = now.plusHours(1).withMinute(0).withSecond(0).withNano(0)

    fun isValid(at: ZonedDateTime, now: ZonedDateTime): Boolean =
        at.isAfter(now.plus(MIN_LEAD)) && at.isBefore(now.plusYears(1))

    fun isScheduled(sendAt: ZonedDateTime, now: ZonedDateTime): Boolean = Duration.between(now, sendAt) > SCHEDULED_AFTER
}

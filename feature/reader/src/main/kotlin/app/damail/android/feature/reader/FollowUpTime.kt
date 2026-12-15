package app.damail.android.feature.reader

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * When a follow-up reminder may fire and how the date and time wheels map to a moment. The server wants a
 * moment later than now and within one year (docs/spec/api.md); the picker only offers moments inside that.
 * Pure functions, so the wheels' arithmetic is unit tested.
 */
internal object FollowUpTime {
    /** The earliest offered moment is this far ahead: "later than now" must still hold when the request arrives. */
    const val MIN_LEAD_MINUTES = 5L

    /** Day wheel: today plus this many days is the last day, safely inside "within one year". */
    const val MAX_DAY_OFFSET = 364

    /** The minute wheel moves in steps of this many minutes. */
    const val MINUTE_STEP = 5

    const val MINUTE_SLOTS = 60 / MINUTE_STEP
    private const val DEFAULT_HOUR = 9

    fun earliest(now: Instant): Instant = now.plus(MIN_LEAD_MINUTES, ChronoUnit.MINUTES)

    fun latest(now: Instant): Instant = now.plus(MAX_DAY_OFFSET.toLong(), ChronoUnit.DAYS)

    fun isValid(at: Instant, now: Instant): Boolean = at >= earliest(now) && at <= latest(now)

    /** [at] moved into the accepted range. */
    fun clamp(at: Instant, now: Instant): Instant = at.coerceIn(earliest(now), latest(now))

    /** The wheels' value: tomorrow at 09:00 for a new reminder, the current one (to the minute step) when editing. */
    fun initial(current: Instant?, now: Instant, zone: ZoneId): LocalDateTime {
        val today = now.atZone(zone).toLocalDate()
        val base = current?.takeIf { isValid(it, now) }?.atZone(zone)?.toLocalDateTime()
            ?: today.plusDays(1).atTime(LocalTime.of(DEFAULT_HOUR, 0))
        return base.withMinute(base.minute / MINUTE_STEP * MINUTE_STEP).truncatedTo(ChronoUnit.MINUTES)
    }

    /** Wheel positions of [at]: days after today, hour, minute slot. */
    fun toWheels(at: LocalDateTime, today: LocalDate): Wheels = Wheels(
        dayOffset = ChronoUnit.DAYS.between(today, at.toLocalDate()).toInt().coerceIn(0, MAX_DAY_OFFSET),
        hour = at.hour,
        minuteSlot = at.minute / MINUTE_STEP,
    )

    /** The moment the wheels show. */
    fun toInstant(wheels: Wheels, today: LocalDate, zone: ZoneId): Instant = today.plusDays(wheels.dayOffset.toLong())
        .atTime(wheels.hour, wheels.minuteSlot * MINUTE_STEP)
        .atZone(zone)
        .toInstant()

    data class Wheels(val dayOffset: Int, val hour: Int, val minuteSlot: Int)
}

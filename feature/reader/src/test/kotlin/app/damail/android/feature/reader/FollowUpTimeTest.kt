package app.damail.android.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class FollowUpTimeTest {
    private val now = Instant.parse("2026-12-14T10:00:00Z")
    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val newYork = ZoneId.of("America/New_York")

    @Test fun `only moments a few minutes to a year ahead are valid`() {
        assertFalse(FollowUpTime.isValid(now, now))
        assertFalse(FollowUpTime.isValid(now.plusSeconds(60), now))
        assertTrue(FollowUpTime.isValid(FollowUpTime.earliest(now), now))
        assertTrue(FollowUpTime.isValid(now.plusSeconds(3 * 24 * 3600), now))
        assertTrue(FollowUpTime.isValid(FollowUpTime.latest(now), now))
        assertFalse(FollowUpTime.isValid(FollowUpTime.latest(now).plusSeconds(1), now))
        assertFalse(FollowUpTime.isValid(Instant.parse("2025-01-01T00:00:00Z"), now))
    }

    @Test fun `clamp moves a moment into the accepted range`() {
        assertEquals(FollowUpTime.earliest(now), FollowUpTime.clamp(now.minusSeconds(3600), now))
        assertEquals(FollowUpTime.latest(now), FollowUpTime.clamp(now.plusSeconds(400L * 24 * 3600), now))
        val inside = Instant.parse("2026-12-20T08:30:00Z")
        assertEquals(inside, FollowUpTime.clamp(inside, now))
    }

    @Test fun `a new reminder starts tomorrow at nine local time`() {
        assertEquals(LocalDateTime.of(2026, 12, 15, 9, 0), FollowUpTime.initial(null, now, shanghai))
        // 10:00 UTC is already 05:00 on the 14th in New York: tomorrow is the 15th there too.
        assertEquals(LocalDateTime.of(2026, 12, 15, 9, 0), FollowUpTime.initial(null, now, newYork))
        // 23:00 UTC is already the 15th in Shanghai, so tomorrow is the 16th.
        assertEquals(LocalDateTime.of(2026, 12, 16, 9, 0), FollowUpTime.initial(null, Instant.parse("2026-12-14T23:00:00Z"), shanghai))
    }

    @Test fun `an existing reminder is shown to the minute step and a stale one is replaced`() {
        val current = Instant.parse("2026-12-20T08:37:45Z")
        assertEquals(LocalDateTime.of(2026, 12, 20, 16, 35), FollowUpTime.initial(current, now, shanghai))
        val past = Instant.parse("2026-12-01T08:00:00Z")
        assertEquals(LocalDateTime.of(2026, 12, 15, 9, 0), FollowUpTime.initial(past, now, shanghai))
    }

    @Test fun `wheels and moments convert both ways`() {
        val today = LocalDate.of(2026, 12, 14)
        val wheels = FollowUpTime.toWheels(LocalDateTime.of(2026, 12, 20, 16, 35), today)
        assertEquals(FollowUpTime.Wheels(dayOffset = 6, hour = 16, minuteSlot = 7), wheels)
        assertEquals(Instant.parse("2026-12-20T08:35:00Z"), FollowUpTime.toInstant(wheels, today, shanghai))
        assertEquals(Instant.parse("2026-12-20T21:35:00Z"), FollowUpTime.toInstant(wheels, today, newYork))
    }

    @Test fun `the day wheel never leaves its range`() {
        val today = LocalDate.of(2026, 12, 14)
        assertEquals(0, FollowUpTime.toWheels(LocalDateTime.of(2026, 12, 1, 9, 0), today).dayOffset)
        assertEquals(FollowUpTime.MAX_DAY_OFFSET, FollowUpTime.toWheels(LocalDateTime.of(2029, 1, 1, 9, 0), today).dayOffset)
    }

    @Test fun `the last offered day is within a year and the minute slots cover the hour`() {
        val today = LocalDate.of(2026, 12, 14)
        val last = FollowUpTime.toInstant(FollowUpTime.Wheels(FollowUpTime.MAX_DAY_OFFSET, 0, 0), today, shanghai)
        assertTrue(last < now.plusSeconds(365L * 24 * 3600))
        assertEquals(12, FollowUpTime.MINUTE_SLOTS)
    }
}

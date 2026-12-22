package app.damail.android.feature.mail.component

import app.damail.android.core.model.AccountSummary
import app.damail.android.feature.mail.data.MailNav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class UpdatedTextTest {
    private val at = Instant.parse("2026-12-14T10:00:00Z").toEpochMilli()

    private fun age(minutes: Long, seconds: Long = 0) = updateAge(at, at + (minutes * 60 + seconds) * 1000)

    @Test fun `the age is told in minutes, then hours, then as a date`() {
        assertEquals(UpdateAge.JustNow, age(0))
        assertEquals(UpdateAge.JustNow, age(0, 59))
        assertEquals(UpdateAge.Minutes(1), age(1))
        assertEquals(UpdateAge.Minutes(59), age(59, 59))
        assertEquals(UpdateAge.Hours(1), age(60))
        assertEquals(UpdateAge.Hours(23), age(24 * 60 - 1))
        assertEquals(UpdateAge.Older, age(24 * 60))
    }

    @Test fun `a server clock ahead of the phone reads as just now`() = assertEquals(UpdateAge.JustNow, age(-5))

    @Test fun `the text is due again at the next full minute`() {
        assertEquals(60_000L, nextAgeChange(at, at))
        assertEquals(15_000L, nextAgeChange(at, at + 3 * 60_000 + 45_000))
        assertEquals(60_000L, nextAgeChange(at, at - 90_000))
    }

    @Test fun `the latest sync of the enabled mailboxes counts`() {
        val nav =
            MailNav(
                accounts = listOf(
                    AccountSummary(1, "A", "a@example.com", lastSyncAt = "2026-12-14T10:00:00.000Z"),
                    AccountSummary(2, "B", "b@example.com", lastSyncAt = "2026-12-14T09:00:00.000Z"),
                    AccountSummary(3, "C", "c@example.com", lastSyncAt = "2026-12-14T11:00:00.000Z", enabled = false),
                    AccountSummary(4, "D", "d@example.com"),
                ),
            )
        assertEquals(Instant.parse("2026-12-14T10:00:00Z"), lastUpdated(nav))
        assertEquals(Instant.parse("2026-12-14T09:00:00Z"), lastUpdated(nav, accountId = 2))
        assertNull(lastUpdated(nav, accountId = 4))
        assertNull(lastUpdated(MailNav()))
    }
}

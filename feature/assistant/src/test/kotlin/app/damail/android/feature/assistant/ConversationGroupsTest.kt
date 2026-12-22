package app.damail.android.feature.assistant

import app.damail.android.core.model.AssistantConversationSummary
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class ConversationGroupsTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val newYork = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 12, 21)

    private fun age(at: String, zone: ZoneId = shanghai) = conversationAge(at, today, zone)

    @Test
    fun `days are the reader's calendar days, not UTC's`() {
        // 16:30 UTC on the 20th: already the 21st in Shanghai, still the 20th in New York.
        assertEquals(ConversationAge.Today, age("2026-12-20T16:30:00Z"))
        assertEquals(ConversationAge.Yesterday, age("2026-12-20T16:30:00Z", newYork))
        // Midnight belongs to the new day.
        assertEquals(ConversationAge.Today, age("2026-12-20T16:00:00Z"))
        assertEquals(ConversationAge.Yesterday, age("2026-12-20T15:59:59Z"))
    }

    @Test
    fun `the past week is the seven days before today`() {
        assertEquals(ConversationAge.PastWeek, age("2026-12-19T04:00:00Z"))
        assertEquals(ConversationAge.PastWeek, age("2026-12-14T04:00:00Z"))
        assertEquals(ConversationAge.Earlier, age("2026-12-13T04:00:00Z"))
    }

    @Test
    fun `days are counted across a change to summer time`() {
        // New York set its clocks forward on 2026-03-08: that day has 23 hours.
        assertEquals(ConversationAge.Yesterday, conversationAge("2026-03-08T05:30:00Z", LocalDate.of(2026, 3, 9), newYork))
        assertEquals(ConversationAge.PastWeek, conversationAge("2026-03-08T04:30:00Z", LocalDate.of(2026, 3, 9), newYork))
    }

    @Test
    fun `a clock that is ahead means today, an unreadable time means earlier`() {
        assertEquals(ConversationAge.Today, age("2026-12-22T09:00:00Z"))
        assertEquals(ConversationAge.Earlier, age(""))
        assertEquals(ConversationAge.Earlier, age("yesterday"))
    }

    @Test
    fun `sections come newest first, keep the server's order and are left out when empty`() {
        val list =
            listOf(
                AssistantConversationSummary(1, "a", "2026-12-21T03:00:00Z"),
                AssistantConversationSummary(2, "b", "2026-12-21T01:00:00Z"),
                AssistantConversationSummary(3, "c", "2026-12-17T01:00:00Z"),
                AssistantConversationSummary(4, "d", "2025-01-01T01:00:00Z"),
            )
        assertEquals(
            listOf(ConversationAge.Today to listOf(1L, 2L), ConversationAge.PastWeek to listOf(3L), ConversationAge.Earlier to listOf(4L)),
            groupConversations(list, today, shanghai).map { group -> group.age to group.conversations.map { it.id } },
        )
        assertEquals(emptyList<ConversationGroup>(), groupConversations(emptyList(), today, shanghai))
    }

    @Test
    fun `the time says what the heading does not`() {
        val at = "2026-12-17T01:05:00Z"
        assertEquals("09:05", conversationTime(at, ConversationAge.Today, Locale.SIMPLIFIED_CHINESE, shanghai))
        assertEquals("09:05", conversationTime(at, ConversationAge.Yesterday, Locale.SIMPLIFIED_CHINESE, shanghai))
        assertEquals("星期四", conversationTime(at, ConversationAge.PastWeek, Locale.SIMPLIFIED_CHINESE, shanghai))
        assertEquals("Thursday", conversationTime(at, ConversationAge.PastWeek, Locale.US, shanghai))
        assertEquals("", conversationTime("", ConversationAge.Earlier, Locale.US, shanghai))
    }
}

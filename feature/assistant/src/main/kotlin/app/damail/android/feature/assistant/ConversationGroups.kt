package app.damail.android.feature.assistant

import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.ui.util.Dates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The sections of the conversation list, newest first. */
internal enum class ConversationAge { Today, Yesterday, PastWeek, Earlier }

internal data class ConversationGroup(val age: ConversationAge, val conversations: List<AssistantConversationSummary>)

/**
 * Splits [conversations] into the sections of the list; empty sections are left out and the given order is kept inside
 * each. The server sends UTC instants, but "today" is a calendar day of the reader: both are compared as dates in [zone]
 * (23:30 UTC is already tomorrow in Shanghai). A time ahead of the phone's clock counts as today, an unreadable one as
 * earlier.
 */
internal fun groupConversations(
    conversations: List<AssistantConversationSummary>,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): List<ConversationGroup> {
    val byAge = conversations.groupBy { conversationAge(it.updatedAt, today, zone) }
    return ConversationAge.entries.mapNotNull { age -> byAge[age]?.let { ConversationGroup(age, it) } }
}

internal fun conversationAge(updatedAt: String, today: LocalDate, zone: ZoneId): ConversationAge {
    val day = runCatching { Instant.parse(updatedAt).atZone(zone).toLocalDate() }.getOrNull() ?: return ConversationAge.Earlier
    return when {
        !day.isBefore(today) -> ConversationAge.Today
        day == today.minusDays(1) -> ConversationAge.Yesterday
        !day.isBefore(today.minusDays(PAST_DAYS)) -> ConversationAge.PastWeek
        else -> ConversationAge.Earlier
    }
}

/**
 * The time next to a conversation, next to what its heading already says: the clock time today and yesterday, the
 * weekday in the past week, the date before that.
 */
internal fun conversationTime(updatedAt: String, age: ConversationAge, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String {
    if (age == ConversationAge.Earlier) return Dates.short(updatedAt, locale)
    val at = runCatching { Instant.parse(updatedAt).atZone(zone) }.getOrNull() ?: return ""
    val format =
        if (age == ConversationAge.PastWeek) {
            DateTimeFormatter.ofPattern("EEEE", locale)
        } else {
            DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
        }
    return at.format(format)
}

private const val PAST_DAYS = 7L

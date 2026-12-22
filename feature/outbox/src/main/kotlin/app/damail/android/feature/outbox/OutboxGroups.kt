package app.damail.android.feature.outbox

import app.damail.android.core.model.DraftStatus
import app.damail.android.core.model.DraftSummary
import java.time.Instant

/** Outbox sections in the order they are shown: what needs the user first, history last. */
internal enum class SectionKind { Pending, Queued, Failed, Drafts, Rejected, Sent }

internal enum class RowState { Draft, Pending, Queued, Scheduled, Sending, Failed, Rejected, Sent }

internal data class OutboxRow(val draft: DraftSummary, val state: RowState) {
    val id: Long get() = draft.id
}

internal data class OutboxSection(val kind: SectionKind, val rows: List<OutboxRow>)

internal object OutboxGroups {
    /** A queued mail further away than this was scheduled by the user; closer ones are in the undo window. */
    const val SCHEDULED_AFTER_MS = 60_000L

    /** The auto-written notes ("AI assistant drafted") repeat the source badge, so they are not shown. */
    private val AUTO_NOTES = setOf("网页起草", "API起草", "MCP起草", "规则起草", "AI 助手起草")
    private val AUTO_NOTE_EN = Regex("^\\S.* drafted$")
    private val WHITESPACE = Regex("\\s+")

    fun rowState(draft: DraftSummary, nowMillis: Long): RowState = when (draft.status) {
        DraftStatus.Pending -> RowState.Pending

        DraftStatus.Queued -> if (sendAtMillis(draft)?.let { it - nowMillis > SCHEDULED_AFTER_MS } ==
            true
        ) {
            RowState.Scheduled
        } else {
            RowState.Queued
        }

        DraftStatus.Sending -> RowState.Sending

        DraftStatus.Failed -> RowState.Failed

        DraftStatus.Rejected -> RowState.Rejected

        DraftStatus.Sent -> RowState.Sent

        DraftStatus.Draft, DraftStatus.Unknown -> RowState.Draft
    }

    /**
     * Splits the list into sections (empty ones are dropped). Queued mail is ordered by when it goes out,
     * everything else newest change first.
     */
    fun group(drafts: List<DraftSummary>, nowMillis: Long): List<OutboxSection> {
        val rows = drafts.map { OutboxRow(it, rowState(it, nowMillis)) }
        fun section(kind: SectionKind, states: Set<RowState>, order: Comparator<OutboxRow>): OutboxSection? =
            rows.filter { it.state in states }.sortedWith(order).takeIf { it.isNotEmpty() }?.let { OutboxSection(kind, it) }

        val newest = compareByDescending<OutboxRow> { it.draft.updatedAt }
        val soonest = compareBy<OutboxRow> { it.draft.sendAt ?: it.draft.updatedAt }
        val latestSent = compareByDescending<OutboxRow> { it.draft.sentAt ?: it.draft.updatedAt }
        return listOfNotNull(
            section(SectionKind.Pending, setOf(RowState.Pending), newest),
            section(SectionKind.Queued, setOf(RowState.Queued, RowState.Scheduled, RowState.Sending), soonest),
            section(SectionKind.Failed, setOf(RowState.Failed), newest),
            section(SectionKind.Drafts, setOf(RowState.Draft), newest),
            section(SectionKind.Rejected, setOf(RowState.Rejected), newest),
            section(SectionKind.Sent, setOf(RowState.Sent), latestSent),
        )
    }

    /** The note worth showing under the subject, or null when it only repeats the source ("AI assistant drafted"). */
    fun displayNote(note: String?): String? {
        val text = note?.trim().orEmpty()
        return text.takeIf { it.isNotEmpty() && it !in AUTO_NOTES && !AUTO_NOTE_EN.matches(it) }
    }

    /** The two grey lines of a row: the note an agent left, else how the mail begins, without its line breaks. */
    fun preview(draft: DraftSummary): String? =
        (displayNote(draft.note) ?: draft.snippet).replace(WHITESPACE, " ").trim().takeIf { it.isNotEmpty() }

    fun sendAtMillis(draft: DraftSummary): Long? = draft.sendAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
}

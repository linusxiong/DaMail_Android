package app.damail.android.feature.outbox

import app.damail.android.core.model.DraftStatus
import app.damail.android.core.model.DraftSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class OutboxGroupsTest {
    private val now = Instant.parse("2026-12-14T10:00:00Z").toEpochMilli()

    private fun draft(
        id: Long,
        status: DraftStatus,
        updatedAt: String = "2026-12-14T09:00:00.000Z",
        sendAt: String? = null,
        sentAt: String? = null,
    ) = DraftSummary(id = id, accountId = 1, status = status, updatedAt = updatedAt, sendAt = sendAt, sentAt = sentAt)

    @Test
    fun `sections come in a fixed order and empty ones are dropped`() {
        val sections = OutboxGroups.group(
            listOf(
                draft(1, DraftStatus.Sent),
                draft(2, DraftStatus.Draft),
                draft(3, DraftStatus.Pending),
                draft(4, DraftStatus.Failed),
                draft(5, DraftStatus.Rejected),
                draft(6, DraftStatus.Queued, sendAt = "2026-12-14T10:00:10.000Z"),
            ),
            now,
        )
        assertEquals(
            listOf(SectionKind.Pending, SectionKind.Queued, SectionKind.Failed, SectionKind.Drafts, SectionKind.Rejected, SectionKind.Sent),
            sections.map { it.kind },
        )
        assertEquals(listOf(SectionKind.Drafts), OutboxGroups.group(listOf(draft(1, DraftStatus.Draft)), now).map { it.kind })
        assertEquals(emptyList<OutboxSection>(), OutboxGroups.group(emptyList(), now))
    }

    @Test
    fun `a queued mail more than a minute away is scheduled, a closer one is in its undo window`() {
        assertEquals(RowState.Queued, OutboxGroups.rowState(draft(1, DraftStatus.Queued, sendAt = "2026-12-14T10:00:30.000Z"), now))
        assertEquals(RowState.Scheduled, OutboxGroups.rowState(draft(1, DraftStatus.Queued, sendAt = "2026-12-14T10:02:00.000Z"), now))
        assertEquals(RowState.Queued, OutboxGroups.rowState(draft(1, DraftStatus.Queued, sendAt = null), now))
        assertEquals(RowState.Queued, OutboxGroups.rowState(draft(1, DraftStatus.Queued, sendAt = "garbage"), now))
    }

    @Test
    fun `queued and scheduled share a section ordered by send time`() {
        val section = OutboxGroups.group(
            listOf(
                draft(1, DraftStatus.Queued, sendAt = "2026-12-20T08:00:00.000Z"),
                draft(2, DraftStatus.Sending, sendAt = "2026-12-14T09:59:59.000Z"),
                draft(3, DraftStatus.Queued, sendAt = "2026-12-14T10:00:08.000Z"),
            ),
            now,
        ).single()
        assertEquals(SectionKind.Queued, section.kind)
        assertEquals(listOf(2L, 3L, 1L), section.rows.map { it.id })
        assertEquals(listOf(RowState.Sending, RowState.Queued, RowState.Scheduled), section.rows.map { it.state })
    }

    @Test
    fun `other sections show the newest change first and sent mail the newest send`() {
        val drafts = OutboxGroups.group(
            listOf(
                draft(1, DraftStatus.Draft, updatedAt = "2026-12-14T08:00:00.000Z"),
                draft(2, DraftStatus.Draft, updatedAt = "2026-12-14T09:30:00.000Z"),
            ),
            now,
        ).single()
        assertEquals(listOf(2L, 1L), drafts.rows.map { it.id })

        val sent = OutboxGroups.group(
            listOf(
                draft(3, DraftStatus.Sent, updatedAt = "2026-12-14T09:59:00.000Z", sentAt = "2026-12-13T10:00:00.000Z"),
                draft(4, DraftStatus.Sent, updatedAt = "2026-12-12T09:59:00.000Z", sentAt = "2026-12-14T09:00:00.000Z"),
            ),
            now,
        ).single()
        assertEquals(listOf(4L, 3L), sent.rows.map { it.id })
    }

    @Test
    fun `an unknown status is shown as a draft`() {
        assertEquals(RowState.Draft, OutboxGroups.rowState(draft(1, DraftStatus.Unknown), now))
    }

    @Test
    fun `automatic notes that repeat the source are hidden`() {
        assertNull(OutboxGroups.displayNote("AI 助手起草"))
        assertNull(OutboxGroups.displayNote("MCP起草"))
        assertNull(OutboxGroups.displayNote("AI assistant drafted"))
        assertNull(OutboxGroups.displayNote("  "))
        assertNull(OutboxGroups.displayNote(null))
        assertEquals("Invoice for November", OutboxGroups.displayNote(" Invoice for November "))
    }

    @Test
    fun `the preview is the note, else the beginning of the text on one line`() {
        val draft = draft(1, DraftStatus.Pending)
        assertEquals("Weekly update", OutboxGroups.preview(draft.copy(note = "Weekly update", snippet = "Hi")))
        assertEquals("Hi both, the slides", OutboxGroups.preview(draft.copy(note = "MCP起草", snippet = "Hi both,\n\nthe  slides\n")))
        assertNull(OutboxGroups.preview(draft.copy(note = null, snippet = " \n")))
    }
}

package app.damail.android.feature.settings.notifications

import app.damail.android.feature.settings.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class NewMailDetectorTest {
    private val now = Instant.parse("2026-12-14T12:00:00Z")

    private fun detect(previous: NewMailState?, vararg inbox: app.damail.android.core.model.ThreadSummary) =
        NewMailDetector.detect(previous, inbox.toList(), now)

    @Test
    fun `first check records a baseline and never notifies old mail`() {
        val result = detect(null, thread("a", 30), thread("b", 20), thread("c", 10))
        assertTrue(result.fresh.isEmpty())
        assertEquals(30L, result.state.watermark)
        assertEquals(listOf("a", "b", "c"), result.state.notified)
    }

    @Test
    fun `first check on an empty inbox starts from zero`() {
        val result = detect(null)
        assertTrue(result.fresh.isEmpty())
        assertEquals(0L, result.state.watermark)
    }

    @Test
    fun `nothing new when the inbox did not change`() {
        val first = detect(null, thread("a", 10))
        val second = detect(first.state, thread("a", 10))
        assertTrue(second.fresh.isEmpty())
        assertEquals(10L, second.state.watermark)
    }

    @Test
    fun `a newer unread thread is reported with sender and subject`() {
        val baseline = detect(null, thread("a", 10)).state
        val result = detect(baseline, thread("b", 11, sender = "Alice", subject = " Hello "), thread("a", 10))
        assertEquals(listOf(NewMail("b", "Alice", "Hello")), result.fresh)
        assertEquals(11L, result.state.watermark)
    }

    @Test
    fun `the sender falls back to the address and then to empty`() {
        val baseline = NewMailState(5, emptyList())
        val result =
            detect(baseline, thread("a", 6, sender = null, address = "a@example.com"), thread("b", 7, sender = " ", address = null))
        assertEquals(listOf("", "a@example.com"), result.fresh.map { it.sender }.sorted())
    }

    @Test
    fun `the same list twice never notifies twice`() {
        val baseline = NewMailState(10, emptyList())
        val inbox = arrayOf(thread("b", 12), thread("a", 11))
        val first = detect(baseline, *inbox)
        val second = detect(first.state, *inbox)
        assertEquals(2, first.fresh.size)
        assertTrue(second.fresh.isEmpty())
    }

    @Test
    fun `read mail and mail below the watermark are skipped but advance the watermark`() {
        val baseline = NewMailState(10, emptyList())
        val result = detect(baseline, thread("read", 15, unread = false), thread("old", 9))
        assertTrue(result.fresh.isEmpty())
        assertEquals(15L, result.state.watermark)
    }

    @Test
    fun `back-filled old mail with fresh ids is not notified`() {
        val baseline = NewMailState(10, emptyList())
        val old = thread("old", 50, lastDate = now.minus(Duration.ofDays(10)).toString())
        val recent = thread("recent", 51, lastDate = now.minus(Duration.ofHours(2)).toString())
        val result = detect(baseline, recent, old)
        assertEquals(listOf("recent"), result.fresh.map { it.threadId })
    }

    @Test
    fun `an unparseable date is skipped instead of crashing`() {
        val result = detect(NewMailState(1, emptyList()), thread("x", 2, lastDate = "yesterday"))
        assertTrue(result.fresh.isEmpty())
    }

    @Test
    fun `a copy of an already notified mail in another mailbox is not notified again`() {
        // Mailbox A's thread "a1" was notified; the same mail arrives in mailbox B and the server now
        // shows B's thread "b1" as the row, listing "a1" as its copy.
        val baseline = NewMailState(10, listOf("a1"))
        val result = detect(baseline, thread("b1", 11, copies = listOf("a1")))
        assertTrue(result.fresh.isEmpty())
        assertEquals(11L, result.state.watermark)
    }

    @Test
    fun `a copy of mail seen at baseline is not notified`() {
        val baseline = detect(null, thread("a1", 10)).state
        val result = detect(baseline, thread("b1", 11, copies = listOf("a1")))
        assertTrue(result.fresh.isEmpty())
    }

    @Test
    fun `copies delivered together are reported once`() {
        val baseline = NewMailState(10, emptyList())
        val result = detect(baseline, thread("a1", 11, copies = listOf("b1")), thread("b1", 12))
        assertEquals(listOf("a1"), result.fresh.map { it.threadId })
        assertTrue("b1" in result.state.notified)
    }

    @Test
    fun `a new reply in an already notified thread notifies again`() {
        val baseline = NewMailState(10, listOf("t1"))
        val result = detect(baseline, thread("t1", 12))
        assertEquals(listOf("t1"), result.fresh.map { it.threadId })
    }

    @Test
    fun `a different user's state is not reused`() {
        // The store returns null for another user (see NewMailStateStoreTest), so detect() starts a baseline.
        val result = detect(null, thread("a", 5))
        assertTrue(result.fresh.isEmpty())
    }

    @Test
    fun `remembered thread ids are capped and newest first`() {
        val many = (1..300).map { thread("t$it", it.toLong()) }.toTypedArray()
        val baseline = NewMailState(0, emptyList())
        val result = detect(baseline, *many)
        assertEquals(NewMailDetector.MAX_REMEMBERED, result.state.notified.size)
        assertEquals("t1", result.state.notified.first())
    }
}

package app.damail.android.feature.settings.notifications

import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.network.DamailException
import app.damail.android.feature.settings.thread
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

private class FakeStates : NewMailStates {
    val saved = HashMap<String, NewMailState>()
    var cleared = 0
    private val checked = MutableStateFlow<Long?>(null)
    override val lastCheckedAt: Flow<Long?> = checked

    override suspend fun load(user: String) = saved[user]

    override suspend fun save(user: String, state: NewMailState, checkedAtMillis: Long) {
        saved[user] = state
        checked.value = checkedAtMillis
    }

    override suspend fun clear() {
        saved.clear()
        cleared++
    }
}

private class FakeNotifier(var allowed: Boolean = true) : NewMailNotifier {
    val shown = ArrayList<List<NewMail>>()

    override fun canPost() = allowed

    override fun show(mail: List<NewMail>) {
        shown += mail
    }

    override fun clearAll() = Unit
}

class NewMailCheckerTest {
    private val now = Instant.parse("2026-12-14T12:00:00Z")
    private val states = FakeStates()
    private val notifier = FakeNotifier()
    private var inbox: () -> List<ThreadSummary> = { emptyList() }
    private var user: String? = "https://mail.example.com/#1"
    private var enabled = true
    private var foreground = false

    private fun checker() = NewMailChecker(
        inbox = { inbox() },
        states = states,
        notifier = notifier,
        user = { user },
        enabled = { enabled },
        isForeground = { foreground },
        now = { now },
    )

    @Test
    fun `first run saves the baseline without notifying`() = runTest {
        inbox = { listOf(thread("a", 10), thread("b", 9)) }
        assertEquals(CheckOutcome.Done, checker().run())
        assertTrue(notifier.shown.isEmpty())
        assertEquals(10L, states.saved.getValue("https://mail.example.com/#1").watermark)
    }

    @Test
    fun `second run notifies new mail once`() = runTest {
        inbox = { listOf(thread("a", 10)) }
        checker().run()
        inbox = { listOf(thread("b", 11, sender = "Alice", subject = "Lunch"), thread("a", 10)) }
        checker().run()
        checker().run()
        assertEquals(listOf(listOf(NewMail("b", "Alice", "Lunch"))), notifier.shown)
    }

    @Test
    fun `nothing is posted while the app is visible but the baseline still advances`() = runTest {
        inbox = { listOf(thread("a", 10)) }
        checker().run()
        foreground = true
        inbox = { listOf(thread("b", 11), thread("a", 10)) }
        checker().run()
        assertTrue(notifier.shown.isEmpty())
        foreground = false
        checker().run()
        assertTrue("mail seen while foreground must not be notified later", notifier.shown.isEmpty())
    }

    @Test
    fun `signed out or switched off does nothing`() = runTest {
        var requests = 0
        inbox = { requests++.let { emptyList() } }
        user = null
        assertEquals(CheckOutcome.Skipped, checker().run())
        user = "u"
        enabled = false
        assertEquals(CheckOutcome.Skipped, checker().run())
        assertEquals(0, requests)
    }

    @Test
    fun `blocked notifications skip the request and reset the baseline`() = runTest {
        inbox = { listOf(thread("a", 10)) }
        checker().run()
        notifier.allowed = false
        var requests = 0
        inbox = { requests++.let { emptyList() } }
        assertEquals(CheckOutcome.Skipped, checker().run())
        assertEquals(0, requests)
        assertEquals(1, states.cleared)
        assertNull(states.saved["https://mail.example.com/#1"])
    }

    @Test
    fun `after the permission is given a baseline is due, so the first new mail is notified`() = runTest {
        // Right after the sign-in the app has not been allowed to notify yet: the first check is skipped.
        notifier.allowed = false
        inbox = { listOf(thread("a", 10)) }
        checker().run()
        assertFalse(checker().needsBaseline())

        notifier.allowed = true
        assertTrue(checker().needsBaseline())
        checker().run()
        assertFalse(checker().needsBaseline())

        inbox = { listOf(thread("b", 11), thread("a", 10)) }
        checker().run()
        assertEquals(listOf("b"), notifier.shown.single().map { it.threadId })
    }

    @Test
    fun `no baseline is due while signed out or switched off`() = runTest {
        user = null
        assertFalse(checker().needsBaseline())
        user = "u"
        enabled = false
        assertFalse(checker().needsBaseline())
    }

    @Test
    fun `network and server errors ask for a retry, an expired session does not`() = runTest {
        inbox = { throw DamailException.Network(IOException("offline")) }
        assertEquals(CheckOutcome.Retry, checker().run())
        inbox = { throw DamailException.Http(500, "boom") }
        assertEquals(CheckOutcome.Retry, checker().run())
        inbox = { throw DamailException.Unauthorized() }
        assertEquals(CheckOutcome.Skipped, checker().run())
        assertTrue(states.saved.isEmpty())
    }

    @Test
    fun `another user starts with a fresh baseline`() = runTest {
        inbox = { listOf(thread("a", 10)) }
        checker().run()
        user = "https://mail.example.com/#2"
        inbox = { listOf(thread("z", 50)) }
        checker().run()
        assertTrue(notifier.shown.isEmpty())
        assertEquals(50L, states.saved.getValue("https://mail.example.com/#2").watermark)
    }
}

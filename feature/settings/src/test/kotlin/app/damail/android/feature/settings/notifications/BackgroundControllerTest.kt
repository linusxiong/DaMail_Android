package app.damail.android.feature.settings.notifications

import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private class FakeScheduler : WorkScheduler {
    val calls = ArrayList<String>()

    override fun schedule() {
        calls += "schedule"
    }

    override fun cancel() {
        calls += "cancel"
    }
}

class BackgroundControllerTest {
    private val signedIn = SessionState.SignedIn(Session("https://mail.example.com/", 1, "user"))

    @Test
    fun `plan follows the session and the switch`() {
        assertEquals(BackgroundPlan.None, backgroundPlan(SessionState.Loading, true))
        assertEquals(BackgroundPlan.Cancel, backgroundPlan(SessionState.SignedOut, true))
        assertEquals(BackgroundPlan.Schedule, backgroundPlan(signedIn, true))
        assertEquals(BackgroundPlan.Cancel, backgroundPlan(signedIn, false))
    }

    @Test
    fun `schedules after sign-in and cancels and forgets on sign-out and when switched off`() = runTest {
        val session = MutableStateFlow<SessionState>(SessionState.Loading)
        val enabled = MutableStateFlow(true)
        val scheduler = FakeScheduler()
        var forgotten = 0
        val job = launch { BackgroundController(session, enabled, scheduler) { forgotten++ }.run() }

        runCurrent()
        assertEquals(emptyList<String>(), scheduler.calls)

        session.value = signedIn
        runCurrent()
        assertEquals(listOf("schedule"), scheduler.calls)
        assertEquals(0, forgotten)

        enabled.value = false
        runCurrent()
        assertEquals(listOf("schedule", "cancel"), scheduler.calls)
        assertEquals(1, forgotten)

        enabled.value = true
        runCurrent()
        session.value = SessionState.SignedOut
        runCurrent()
        assertEquals(listOf("schedule", "cancel", "schedule", "cancel"), scheduler.calls)
        assertEquals(2, forgotten)
        job.cancel()
    }

    @Test
    fun `an unchanged plan does not reschedule`() = runTest {
        val session = MutableStateFlow<SessionState>(signedIn)
        val enabled = MutableStateFlow(true)
        val scheduler = FakeScheduler()
        val job = launch { BackgroundController(session, enabled, scheduler) {}.run() }
        runCurrent()
        // Another signed-in value (e.g. a refreshed session object) maps to the same plan.
        session.value = SessionState.SignedIn(Session("https://mail.example.com/", 1, "renamed"))
        runCurrent()
        assertEquals(listOf("schedule"), scheduler.calls)
        job.cancel()
    }
}

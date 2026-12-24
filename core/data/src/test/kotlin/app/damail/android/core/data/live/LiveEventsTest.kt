package app.damail.android.core.data.live

import app.damail.android.core.data.session.Session
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.model.LiveEvent
import app.damail.android.core.network.AccessGate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LiveEventsTest {
    private val session = MutableStateFlow<SessionState>(signedIn(1))
    private val seen = ArrayList<LiveEvent>()

    /** What each connection does, in order; the ones after that connect and stay open. */
    private val script = ArrayDeque<Flow<LiveEvent>>()
    private var connections = 0

    private val catchUp =
        listOf(
            LiveEvent.MessagesUpdated(accountId = LiveEvent.ANY_ACCOUNT, folderId = 0),
            LiveEvent.DraftsUpdated(accountId = LiveEvent.ANY_ACCOUNT, draftId = 0, status = ""),
            LiveEvent.FollowUpsUpdated(accountId = LiveEvent.ANY_ACCOUNT),
        )

    private fun signedIn(user: Long) = SessionState.SignedIn(Session("https://mail.example.com/", user, "user$user"))

    private fun open(): Flow<LiveEvent> = flow {
        emit(LiveEvent.Ready)
        awaitCancellation()
    }

    private fun TestScope.live(): LiveEvents {
        val live =
            LiveEvents(
                connect = {
                    connections++
                    script.removeFirstOrNull() ?: open()
                },
                gate = AccessGate(),
                session = session,
                scope = backgroundScope,
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { live.events.collect { seen += it } }
        return live
    }

    @Test
    fun `the first connection does not reload what the screens just loaded`() = runTest {
        live().setForeground(true)
        runCurrent()
        assertEquals(listOf<LiveEvent>(LiveEvent.Ready), seen)
    }

    @Test
    fun `back in the foreground the screens catch up on what happened meanwhile`() = runTest {
        val live = live()
        live.setForeground(true)
        runCurrent()
        live.setForeground(false)
        runCurrent()
        seen.clear()
        live.setForeground(true)
        runCurrent()
        assertEquals(2, connections)
        assertEquals(listOf(LiveEvent.Ready) + catchUp, seen)
    }

    @Test
    fun `a connection that broke catches up once it is back`() = runTest {
        script +=
            flow {
                emit(LiveEvent.Ready)
                throw IOException("event stream closed")
            }
        live().setForeground(true)
        runCurrent()
        assertEquals(listOf<LiveEvent>(LiveEvent.Ready), seen)
        seen.clear()
        advanceTimeBy(1_001)
        assertEquals(listOf(LiveEvent.Ready) + catchUp, seen)
    }

    @Test
    fun `when the first attempts fail the first connection catches up`() = runTest {
        script += flow { throw IOException("no network") }
        live().setForeground(true)
        runCurrent()
        assertTrue(seen.isEmpty())
        advanceTimeBy(1_001)
        assertEquals(listOf(LiveEvent.Ready) + catchUp, seen)
    }

    @Test
    fun `another user starts fresh`() = runTest {
        val live = live()
        live.setForeground(true)
        runCurrent()
        session.value = SessionState.SignedOut
        runCurrent()
        seen.clear()
        session.value = signedIn(2)
        runCurrent()
        assertEquals(listOf<LiveEvent>(LiveEvent.Ready), seen)
    }
}

package app.damail.android.feature.assistant

import app.cash.turbine.test
import app.damail.android.core.model.ASSISTANT_STOPPED
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.model.AssistantStepStatus
import app.damail.android.core.model.AssistantUsage
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ChatMessageTest {
    private fun reply() = ChatMessage(1, AssistantMessage(AssistantRole.Assistant), streaming = true)

    @Test
    fun `text deltas append`() {
        val m = reply().apply(AssistantEvent.Text("Hel")).apply(AssistantEvent.Text("lo"))
        assertEquals("Hello", m.message.content)
        assertTrue(m.streaming)
    }

    @Test
    fun `tool calls run and finish`() {
        val running = reply().apply(AssistantEvent.ToolStart("t1", "search_emails", "Search mail: bills"))
        assertEquals(AssistantStepStatus.Running, running.message.steps.single().status)

        val done = running.apply(AssistantEvent.ToolDone("t1", ok = true, summary = "Found 3", draftId = null))
        val step = done.message.steps.single()
        assertEquals("Search mail: bills", step.label)
        assertEquals(AssistantStepStatus.Ok, step.status)
        assertEquals("Found 3", step.summary)

        val failed = done.apply(
            AssistantEvent.ToolStart("t2", "draft_email", "Draft"),
        ).apply(AssistantEvent.ToolDone("t2", false, "No recipient", 9))
        assertEquals(AssistantStepStatus.Error, failed.message.steps[1].status)
        assertEquals(9L, failed.message.steps[1].draftId)
        // The first step is untouched by the second one's result.
        assertEquals(AssistantStepStatus.Ok, failed.message.steps[0].status)
    }

    @Test
    fun `model, usage and server errors are recorded`() {
        val usage = AssistantUsage(inputTokens = 10, outputTokens = 5)
        val m = reply()
            .apply(AssistantEvent.Model("m1", "Main"))
            .apply(AssistantEvent.Usage(usage))
            .apply(AssistantEvent.Error("AI is not enabled"))
        assertEquals("m1", m.message.model)
        assertEquals("Main", m.message.channelName)
        assertEquals(usage, m.message.usage)
        assertEquals("AI is not enabled", m.serverError)
    }

    @Test
    fun `events that do not concern the answer return the same instance`() {
        val m = reply()
        assertSame(m, m.apply(AssistantEvent.Thinking("hmm")))
        assertSame(m, m.apply(AssistantEvent.Conversation(1, "t")))
        assertSame(m, m.apply(AssistantEvent.Title(1, "t")))
        assertSame(m, m.apply(AssistantEvent.Done))
    }

    @Test
    fun `finishing trims the text and stops unfinished tool calls`() {
        val m = reply().apply(
            AssistantEvent.Text("  answer\n\n "),
        ).apply(AssistantEvent.ToolStart("t1", "x", "Search")).finish(stopped = true)
        assertEquals("answer", m.message.content)
        assertEquals(AssistantStepStatus.Error, m.message.steps.single().status)
        assertEquals(ASSISTANT_STOPPED, m.message.steps.single().summary)
        assertTrue(!m.streaming)
        // Something was produced, so it is a partial answer, not an empty stopped one.
        assertNull(m.message.error)
    }

    @Test
    fun `stopping before anything arrived marks the answer as stopped`() {
        val m = reply().finish(stopped = true)
        assertEquals(ASSISTANT_STOPPED, m.message.error)
        assertTrue(m.stopped)
        assertNull(m.serverError)
    }

    @Test
    fun `an answer that completed empty is not marked stopped`() {
        assertNull(reply().finish(stopped = false).message.error)
    }

    @Test
    fun `a server error survives finishing and a local failure is attached`() {
        val failure = DamailException.Network(IOException("down"))
        val m = reply().apply(AssistantEvent.Error("boom")).finish(stopped = false, failure = failure)
        assertEquals("boom", m.serverError)
        assertSame(failure, m.failure)
    }

    @Test
    fun `batching merges text deltas inside the window and keeps order`() = runTest {
        val upstream = flow {
            emit(AssistantEvent.Text("a"))
            emit(AssistantEvent.Text("b"))
            delay(10)
            emit(AssistantEvent.Text("c"))
            delay(100)
            emit(AssistantEvent.ToolStart("t1", "x", "Search"))
            emit(AssistantEvent.Text("d"))
        }
        upstream.batchText(50).test {
            assertEquals(AssistantEvent.Text("abc"), awaitItem())
            assertEquals(AssistantEvent.ToolStart("t1", "x", "Search"), awaitItem())
            // The tail is flushed when the stream ends, not after another window.
            assertEquals(AssistantEvent.Text("d"), awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `other events flush pending text first`() = runTest {
        val upstream = flow {
            emit(AssistantEvent.Text("x"))
            emit(AssistantEvent.ToolStart("t1", "n", "L"))
        }
        upstream.batchText(1_000).test {
            assertEquals(AssistantEvent.Text("x"), awaitItem())
            assertEquals(AssistantEvent.ToolStart("t1", "n", "L"), awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `batching delivers pending text before a failure`() = runTest {
        val failure = DamailException.Network(IOException("reset"))
        val upstream = flow {
            emit(AssistantEvent.Text("partial"))
            throw failure
        }
        upstream.batchText(50).test {
            assertEquals(AssistantEvent.Text("partial"), awaitItem())
            // Coroutines may hand over a copy of the exception (stack trace recovery); type and text are what matter.
            val error = awaitError()
            assertTrue(error is DamailException.Network)
            assertEquals("reset", error.message)
        }
    }

    @Test
    fun `a zero window leaves the stream untouched`() = runTest {
        flow {
            emit(AssistantEvent.Text("a"))
            emit(AssistantEvent.Text("b"))
        }.batchText(0).test {
            assertEquals(AssistantEvent.Text("a"), awaitItem())
            assertEquals(AssistantEvent.Text("b"), awaitItem())
            awaitComplete()
        }
    }
}

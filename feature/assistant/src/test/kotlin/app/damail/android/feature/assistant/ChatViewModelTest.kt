package app.damail.android.feature.assistant

import app.damail.android.core.model.ASSISTANT_STOPPED
import app.damail.android.core.model.AssistantChannel
import app.damail.android.core.model.AssistantContext
import app.damail.android.core.model.AssistantConversation
import app.damail.android.core.model.AssistantEffort
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.AssistantModelDefault
import app.damail.android.core.model.AssistantModels
import app.damail.android.core.model.AssistantRole
import app.damail.android.core.model.AssistantStepStatus
import app.damail.android.core.model.AssistantUsage
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private val gateway = FakeGateway()
    private val prefs = FakePreferences()

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(conversationId: Long? = null, contextThreadId: String? = null, batchMillis: Long = 0): ChatViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        return ChatViewModel(gateway, prefs, conversationId, contextThreadId, batchMillis)
    }

    private val ChatViewModel.reply get() = state.value.messages.last()

    // ---- streaming ----

    @Test
    fun `a new chat takes its id and title from the stream and sends it with later questions`() {
        val vm = vm()
        assertNull(vm.state.value.conversationId)
        assertTrue(vm.send("What bills are due?"))
        assertNull(gateway.requests.single().conversationId)

        gateway.stream.trySend(AssistantEvent.Conversation(7, "What bills are due?"))
        gateway.stream.trySend(AssistantEvent.Title(7, "Bills due"))
        gateway.stream.trySend(AssistantEvent.Text("Two bills."))
        gateway.stream.trySend(AssistantEvent.Done)
        gateway.stream.close()

        assertEquals(7L, vm.state.value.conversationId)
        assertEquals("Bills due", vm.state.value.title)
        assertFalse(vm.state.value.streaming)

        assertTrue(vm.send("And the amounts?"))
        assertEquals(7L, gateway.requests.last().conversationId)
    }

    @Test
    fun `rename and delete from the chat header go to the server and update the screen`() {
        val vm = vm(conversationId = 7)
        gateway.serverConversations[7] = AssistantConversation(7, "Old", emptyList())
        vm.reload()
        vm.rename("  New title ")
        assertEquals(listOf(7L to "New title"), gateway.renames)
        assertEquals("New title", vm.state.value.title)

        vm.delete()
        assertEquals(listOf(7L), gateway.deletes)
        assertTrue(vm.state.value.deleted)
    }

    @Test
    fun `a refused rename or delete is reported once and the chat stays`() {
        val vm = vm(conversationId = 7)
        gateway.actionError = DamailException.Http(403, "Forbidden")
        vm.rename("x")
        assertNotNull(vm.state.value.actionError)
        vm.dismissActionError()
        assertNull(vm.state.value.actionError)
        vm.delete()
        assertFalse(vm.state.value.deleted)
        assertNotNull(vm.state.value.actionError)
    }

    @Test
    fun `a new chat without an id cannot be renamed or deleted`() {
        val vm = vm()
        vm.rename("x")
        vm.delete()
        assertTrue(gateway.renames.isEmpty() && gateway.deletes.isEmpty())
        assertFalse(vm.state.value.deleted)
    }

    @Test
    fun `text deltas grow only the answer being generated`() {
        val vm = vm()
        vm.send("hi")
        val question = vm.state.value.messages[0]
        gateway.stream.trySend(AssistantEvent.Text("Hel"))
        assertEquals("Hel", vm.reply.message.content)
        assertTrue(vm.reply.streaming)
        assertTrue(vm.state.value.streaming)
        gateway.stream.trySend(AssistantEvent.Text("lo"))
        assertEquals("Hello", vm.reply.message.content)
        // Rows above the answer keep their identity, so the list skips them.
        assertSame(question, vm.state.value.messages[0])
        assertEquals(2, vm.state.value.messages.size)

        gateway.stream.close()
        assertFalse(vm.reply.streaming)
        assertFalse(vm.state.value.streaming)
        assertEquals("Hello", vm.reply.message.content)
        assertEquals(AssistantRole.Assistant, vm.reply.message.role)
    }

    @Test
    fun `tool calls show as steps while they run`() {
        val vm = vm()
        vm.send("search")
        gateway.stream.trySend(AssistantEvent.ToolStart("t1", "search_emails", "Search mail"))
        assertEquals(AssistantStepStatus.Running, vm.reply.message.steps.single().status)
        gateway.stream.trySend(AssistantEvent.ToolDone("t1", true, "Found 2", null))
        assertEquals(AssistantStepStatus.Ok, vm.reply.message.steps.single().status)
        gateway.stream.close()
        assertEquals("Found 2", vm.reply.message.steps.single().summary)
    }

    @Test
    fun `a whole answer with a tool round ends as the web would store it`() {
        val vm = vm()
        vm.send("What is new?")
        listOf(
            AssistantEvent.Conversation(3, "What is new?"),
            AssistantEvent.Model("m1", "Main"),
            AssistantEvent.Title(3, "New mail"),
            AssistantEvent.Text("Let me look. "),
            AssistantEvent.ToolStart("call_1", "search_emails", "Search mail: is:unread"),
            AssistantEvent.ToolDone("call_1", true, "Found 3+", null),
            AssistantEvent.Text("\n\n"),
            AssistantEvent.Text("You have a **new message** [#38].\n"),
            AssistantEvent.Usage(AssistantUsage(inputTokens = 120, outputTokens = 52, rounds = 2)),
        ).forEach { gateway.stream.trySend(it) }
        gateway.stream.close()

        val reply = vm.reply.message
        assertEquals("Let me look. \n\nYou have a **new message** [#38].", reply.content)
        assertEquals("m1", reply.model)
        assertEquals(AssistantStepStatus.Ok, reply.steps.single().status)
        assertEquals(2, reply.usage?.rounds)
        assertEquals("New mail", vm.state.value.title)
        assertEquals(3L, vm.state.value.conversationId)
        assertNull(vm.reply.message.error)
        // What the cache gets is what the server would return for this conversation.
        assertEquals(reply, gateway.saved.single().messages.last())
    }

    @Test
    fun `thinking deltas cost no state change`() {
        val vm = vm()
        vm.send("hi")
        val before = vm.state.value
        gateway.stream.trySend(AssistantEvent.Thinking("hmm"))
        assertSame(before, vm.state.value)
    }

    @Test
    fun `stop cancels the request and keeps the partial answer`() {
        val vm = vm()
        vm.send("write a lot")
        gateway.stream.trySend(AssistantEvent.Text("  Partial answer "))
        gateway.stream.trySend(AssistantEvent.ToolStart("t1", "x", "Search"))

        vm.stop()

        assertTrue(gateway.upstreamCancelled)
        assertFalse(vm.state.value.streaming)
        assertFalse(vm.reply.streaming)
        assertEquals("Partial answer", vm.reply.message.content)
        assertEquals(ASSISTANT_STOPPED, vm.reply.message.steps.single().summary)
        assertNull(vm.reply.failure)
        assertNull(vm.reply.message.error)
        // The next question can be asked right away.
        assertTrue(vm.send("next"))
    }

    @Test
    fun `stopping before any output marks the answer stopped`() {
        val vm = vm()
        vm.send("hi")
        vm.stop()
        assertTrue(vm.reply.stopped)
        assertNull(vm.reply.serverError)
    }

    @Test
    fun `an error event shows on the answer and the stream still ends cleanly`() {
        val vm = vm()
        vm.send("hi")
        gateway.stream.trySend(AssistantEvent.Conversation(3, "hi"))
        gateway.stream.trySend(AssistantEvent.Error("AI is not enabled"))
        gateway.stream.close()
        assertEquals("AI is not enabled", vm.reply.serverError)
        assertNull(vm.reply.failure)
        assertFalse(vm.state.value.streaming)
        assertEquals(3L, vm.state.value.conversationId)
    }

    @Test
    fun `a broken connection keeps the text so far and reports the failure`() {
        val vm = vm()
        vm.send("hi")
        gateway.stream.trySend(AssistantEvent.Text("Half an ans"))
        gateway.stream.close(DamailException.Network(IOException("reset")))
        assertEquals("Half an ans", vm.reply.message.content)
        assertTrue(vm.reply.failure is DamailException.Network)
        assertFalse(vm.state.value.streaming)
    }

    @Test
    fun `a rejected request is a failure with the server text`() {
        val vm = vm()
        vm.send("hi")
        gateway.stream.close(DamailException.Http(503, "Too many AI requests are queued; try again later"))
        val failure = vm.reply.failure as DamailException.Http
        assertEquals(503, failure.status)
        assertEquals("Too many AI requests are queued; try again later", failure.message)
    }

    @Test
    fun `retry after a failed request replaces the local pair`() {
        val vm = vm()
        vm.send("hi")
        gateway.stream.close(DamailException.Http(503, "busy"))
        assertEquals(2, vm.state.value.messages.size)

        vm.retry()
        assertEquals(2, gateway.requests.size)
        assertEquals("hi", gateway.requests.last().content)
        assertEquals(2, vm.state.value.messages.size)
        assertTrue(vm.reply.streaming)
        assertNull(vm.reply.failure)

        gateway.stream.trySend(AssistantEvent.Text("ok"))
        gateway.stream.close()
        assertEquals("ok", vm.reply.message.content)
    }

    @Test
    fun `retry after a server reported error keeps the stored pair and asks again`() {
        val vm = vm()
        vm.send("hi")
        gateway.stream.trySend(AssistantEvent.Error("boom"))
        gateway.stream.close()

        vm.retry()
        assertEquals(4, vm.state.value.messages.size)
        assertEquals("boom", vm.state.value.messages[1].serverError)
    }

    @Test
    fun `retry resends the attached email`() {
        val vm = vm(contextThreadId = "thread-1")
        vm.send("summarize")
        gateway.stream.close(DamailException.Network(IOException()))
        vm.retry()
        assertEquals("thread-1", gateway.requests.last().context?.threadId)
    }

    @Test
    fun `blank text and a second send while answering are ignored`() {
        val vm = vm()
        assertFalse(vm.send("   "))
        assertTrue(vm.send("one"))
        assertFalse(vm.send("two"))
        assertEquals(1, gateway.requests.size)
        assertEquals(2, vm.state.value.messages.size)
    }

    @Test
    fun `the question is sent trimmed`() {
        val vm = vm()
        vm.send("  hello \n")
        assertEquals("hello", gateway.requests.single().content)
        assertEquals("hello", vm.state.value.messages[0].message.content)
    }

    @Test
    fun `finished answers are saved for instant reopening, failed ones are not`() {
        val vm = vm()
        vm.send("hi")
        gateway.stream.trySend(AssistantEvent.Conversation(4, "hi"))
        gateway.stream.trySend(AssistantEvent.Text("Hello"))
        gateway.stream.close()
        val saved = gateway.saved.single()
        assertEquals(4L, saved.id)
        assertEquals(listOf("hi", "Hello"), saved.messages.map { it.content })

        vm.send("again")
        gateway.stream.close(DamailException.Network(IOException()))
        assertEquals(1, gateway.saved.size)
    }

    @Test
    fun `text arrives in a few batches when a window is set`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val vm = ChatViewModel(gateway, prefs, null, null, textBatchMillis = 50)
        vm.send("hi")
        testScheduler.runCurrent()
        repeat(10) { gateway.stream.trySend(AssistantEvent.Text("x")) }
        testScheduler.runCurrent()
        assertEquals("", vm.reply.message.content)
        advanceTimeBy(60)
        assertEquals("xxxxxxxxxx", vm.reply.message.content)
        gateway.stream.close()
        testScheduler.advanceUntilIdle()
        assertFalse(vm.state.value.streaming)
    }

    // ---- email context ----

    @Test
    fun `an opened email becomes a removable chip with its subject and is sent as context once`() {
        gateway.subject = "Quarterly invoice"
        val vm = vm(contextThreadId = "thread-9")
        assertEquals(ThreadContext("thread-9", "Quarterly invoice"), vm.state.value.context)

        vm.send("Summarize this")
        val request = gateway.requests.single()
        assertEquals("thread-9", request.context?.threadId)
        assertEquals(AssistantContext("thread-9", "Quarterly invoice"), vm.state.value.messages[0].message.context)
        // Moves into the question's bubble; later questions do not carry it again.
        assertNull(vm.state.value.context)
        gateway.stream.close()
        vm.send("And the sender?")
        assertNull(gateway.requests.last().context)
    }

    @Test
    fun `removing the chip sends no context`() {
        val vm = vm(contextThreadId = "thread-9")
        vm.removeContext()
        assertNull(vm.state.value.context)
        vm.send("hi")
        assertNull(gateway.requests.single().context)
    }

    @Test
    fun `a thread that cannot be loaded keeps the chip without a subject`() {
        gateway.subjectError = DamailException.Http(404, "Conversation not found")
        val vm = vm(contextThreadId = "gone")
        assertEquals(ThreadContext("gone", ""), vm.state.value.context)
    }

    // ---- history ----

    private val history =
        AssistantConversation(
            5,
            "Bills",
            listOf(AssistantMessage(AssistantRole.User, "bills?"), AssistantMessage(AssistantRole.Assistant, "Two [#3].")),
        )

    @Test
    fun `an existing conversation shows the server history`() {
        gateway.serverConversations[5] = history
        val vm = vm(conversationId = 5)
        val s = vm.state.value
        assertEquals(5L, s.conversationId)
        assertEquals("Bills", s.title)
        assertEquals(listOf("bills?", "Two [#3]."), s.messages.map { it.message.content })
        assertFalse(s.loadingHistory)
        assertNull(s.historyError)
        assertTrue(vm.state.value.canSend)
    }

    @Test
    fun `the cached history is replaced without churn when the server copy is identical`() {
        gateway.cachedConversations[5] = history
        gateway.serverConversations[5] = history.copy()
        val vm = vm(conversationId = 5)
        assertEquals(listOf(0L, 1L), vm.state.value.messages.map { it.key })
        val rows = vm.state.value.messages
        vm.reload()
        assertSame(rows, vm.state.value.messages)
    }

    @Test
    fun `a new server copy replaces the cached one`() {
        gateway.cachedConversations[5] = history
        gateway.serverConversations[5] = history.copy(messages = history.messages + AssistantMessage(AssistantRole.User, "more"))
        val vm = vm(conversationId = 5)
        assertEquals(3, vm.state.value.messages.size)
    }

    @Test
    fun `a conversation opens once its newest answers are ready to draw, the others follow`() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        gateway.serverConversations[5] = conversation(5, *Array(12) { "message $it" })
        val prepared = mutableListOf<List<String>>()
        val gate = CompletableDeferred<Unit>()
        val vm =
            ChatViewModel(gateway, prefs, conversationId = 5, contextThreadId = null) {
                prepared += it
                gate.await()
            }
        assertEquals(listOf(listOf("message 11", "message 9", "message 7", "message 5")), prepared)
        assertTrue(vm.state.value.loadingHistory)
        gate.complete(Unit)
        assertEquals(12, vm.state.value.messages.size)
        assertEquals(listOf("message 11", "message 9", "message 7", "message 5", "message 3", "message 1"), prepared.last())
    }

    @Test
    fun `without cache a failed load is an error that can be retried`() {
        gateway.conversationError = DamailException.Network(IOException())
        val vm = vm(conversationId = 5)
        assertNotNull(vm.state.value.historyError)
        assertFalse(vm.state.value.loadingHistory)
        assertFalse(vm.state.value.canSend)

        gateway.conversationError = null
        gateway.serverConversations[5] = history
        vm.reload()
        assertNull(vm.state.value.historyError)
        assertEquals(2, vm.state.value.messages.size)
    }

    @Test
    fun `with a cache a failed refresh is not an error`() {
        gateway.cachedConversations[5] = history
        gateway.conversationError = DamailException.Network(IOException())
        val vm = vm(conversationId = 5)
        assertNull(vm.state.value.historyError)
        assertEquals(2, vm.state.value.messages.size)
        assertTrue(vm.state.value.canSend)
    }

    @Test
    fun `a deleted conversation reports the server text`() {
        val vm = vm(conversationId = 99)
        assertEquals("Conversation not found", vm.state.value.historyError?.message)
    }

    @Test
    fun `asking in an existing conversation appends to its history`() {
        gateway.serverConversations[5] = history
        val vm = vm(conversationId = 5)
        vm.send("and the amounts?")
        assertEquals(5L, gateway.requests.single().conversationId)
        assertEquals(4, vm.state.value.messages.size)
        assertEquals(listOf(0L, 1L, 2L, 3L), vm.state.value.messages.map { it.key })
    }

    // ---- models ----

    private val models =
        AssistantModels(
            listOf(AssistantChannel("c1", "Main", "anthropic", listOf("model-a", "model-b"))),
            AssistantModelDefault("c1", "model-a", "anthropic", AssistantEffort.Medium),
        )

    @Test
    fun `the picked model and effort go into the request`() {
        gateway.serverModels = models
        val vm = vm()
        vm.selectModel(ModelOption("c1", "Main", "model-b", "anthropic"))
        vm.selectEffort(AssistantEffort.High)
        assertEquals(ModelSelection("c1", "model-b", AssistantEffort.High), prefs.state.value)

        vm.send("hi")
        val request = gateway.requests.single()
        assertEquals("c1", request.channelId)
        assertEquals("model-b", request.model)
        assertEquals(AssistantEffort.High, request.effort)
    }

    @Test
    fun `nothing picked sends no model fields`() {
        gateway.serverModels = models
        val vm = vm()
        vm.send("hi")
        val request = gateway.requests.single()
        assertNull(request.channelId)
        assertNull(request.model)
        assertNull(request.effort)
    }

    @Test
    fun `a remembered pick that no longer exists is not sent`() {
        gateway.serverModels = models
        prefs.state.value = ModelSelection("c1", "removed", AssistantEffort.Max)
        val vm = vm()
        vm.send("hi")
        val request = gateway.requests.single()
        assertNull(request.model)
        assertEquals(AssistantEffort.Max, request.effort)
    }

    @Test
    fun `without models from the server the pickers stay hidden and nothing is sent`() {
        val vm = vm()
        assertNull(vm.state.value.choices)
        vm.send("hi")
        assertNull(gateway.requests.single().model)
    }

    // ---- citations ----

    @Test
    fun `a cited email resolves to its thread, or null when it is gone`() = runTest {
        gateway.citations[12] = AssistantMessageRef(12, "thread-12", "Invoice")
        val vm = vm()
        assertEquals("thread-12", vm.threadOfCitedMessage(12))
        assertNull(vm.threadOfCitedMessage(13))
    }

    @Test
    fun `a cited email can be looked up for the sources list, null when it is gone`() = runTest {
        val email = AssistantMessageRef(12, "thread-12", "Invoice")
        gateway.citations[12] = email
        val vm = vm()
        assertEquals(email, vm.citedMessage(12))
        assertNull(vm.citedMessage(13))
    }

    // ---- coming back to the screen ----

    private fun conversation(id: Long, vararg contents: String) = AssistantConversation(
        id,
        "Bills",
        contents.mapIndexed { i, text -> AssistantMessage(if (i % 2 == 0) AssistantRole.User else AssistantRole.Assistant, text) },
    )

    @Test
    fun `coming back shows questions asked on the web meanwhile`() {
        gateway.serverConversations[5] = conversation(5, "What is due?", "Two bills.")
        val vm = vm(conversationId = 5)
        assertEquals(2, vm.state.value.messages.size)

        gateway.serverConversations[5] = conversation(5, "What is due?", "Two bills.", "And next week?", "One more.")
        vm.refresh()
        val messages = vm.state.value.messages
        assertEquals(listOf("What is due?", "Two bills.", "And next week?", "One more."), messages.map { it.message.content })
        assertEquals(listOf(0L, 1L, 2L, 3L), messages.map { it.key })
    }

    @Test
    fun `no refetch for a chat without an id, while an answer streams, or while the first load is still on its way`() {
        val fresh = vm()
        fresh.refresh()
        assertEquals(0, gateway.fetchCalls)

        val gate = CompletableDeferred<Unit>()
        gateway.fetchGate = gate
        gateway.serverConversations[5] = conversation(5, "What is due?", "Two bills.")
        val opening = vm(conversationId = 5)
        // The screen's first resume comes while the load started on open is still running.
        opening.refresh()
        assertEquals(1, gateway.fetchCalls)
        gate.complete(Unit)
        assertEquals(2, opening.state.value.messages.size)

        gateway.fetchGate = null
        assertTrue(opening.send("And next week?"))
        opening.refresh()
        assertEquals(1, gateway.fetchCalls)
        assertTrue(opening.state.value.streaming)
    }

    @Test
    fun `a failed refetch keeps what is on screen`() {
        gateway.serverConversations[5] = conversation(5, "What is due?", "Two bills.")
        val vm = vm(conversationId = 5)
        gateway.conversationError = DamailException.Network(IOException("offline"))
        vm.refresh()
        assertEquals(2, vm.state.value.messages.size)
        assertNull(vm.state.value.historyError)
    }
}

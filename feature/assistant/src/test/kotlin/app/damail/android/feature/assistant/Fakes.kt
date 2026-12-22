package app.damail.android.feature.assistant

import app.damail.android.core.model.AssistantChatRequest
import app.damail.android.core.model.AssistantConversation
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.AssistantModels
import app.damail.android.core.network.DamailException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.onCompletion

/** In-memory [AssistantGateway]; the test pushes stream events through [stream]. */
class FakeGateway : AssistantGateway {
    val list = MutableStateFlow<List<AssistantConversationSummary>?>(null)
    var refreshError: DamailException? = null
    var refreshCalls = 0

    /** When set, list refreshes wait for it: lets a test hold one refresh "on its way". */
    var refreshGate: CompletableDeferred<Unit>? = null
    var actionError: DamailException? = null
    val renames = mutableListOf<Pair<Long, String>>()
    val deletes = mutableListOf<Long>()

    val cachedConversations = mutableMapOf<Long, AssistantConversation>()
    val serverConversations = mutableMapOf<Long, AssistantConversation>()
    var conversationError: DamailException? = null
    var fetchCalls = 0

    /** When set, conversation fetches wait for it. */
    var fetchGate: CompletableDeferred<Unit>? = null
    val saved = mutableListOf<AssistantConversation>()

    var cachedModels: AssistantModels? = null
    var serverModels: AssistantModels? = null

    var subject: String = "Invoice"
    var subjectError: DamailException? = null
    val citations = mutableMapOf<Long, AssistantMessageRef>()

    /** One channel per started chat; the test feeds and closes it. */
    private var current = Channel<AssistantEvent>(Channel.UNLIMITED)
    val requests = mutableListOf<AssistantChatRequest>()
    var upstreamCancelled = false

    val stream: Channel<AssistantEvent> get() = current

    override fun observeConversations(): Flow<List<AssistantConversationSummary>?> = list

    override suspend fun refreshConversations() {
        refreshCalls++
        refreshGate?.await()
        refreshError?.let { throw it }
    }

    override suspend fun rename(id: Long, title: String): String {
        actionError?.let { throw it }
        renames += id to title
        list.value = list.value?.map { if (it.id == id) it.copy(title = title) else it }
        return title
    }

    override suspend fun delete(id: Long) {
        actionError?.let { throw it }
        deletes += id
        list.value = list.value?.filterNot { it.id == id }
    }

    override suspend fun cachedConversation(id: Long): AssistantConversation? = cachedConversations[id]

    override suspend fun fetchConversation(id: Long): AssistantConversation {
        fetchCalls++
        fetchGate?.await()
        conversationError?.let { throw it }
        return serverConversations[id] ?: throw DamailException.Http(404, "Conversation not found")
    }

    override suspend fun saveConversation(conversation: AssistantConversation) {
        saved += conversation
    }

    val excerpts = mutableMapOf<Long, String>()

    override suspend fun excerpt(conversation: AssistantConversationSummary): String? = excerpts[conversation.id]

    override fun chat(request: AssistantChatRequest): Flow<AssistantEvent> {
        requests += request
        upstreamCancelled = false
        current = Channel(Channel.UNLIMITED)
        return current.consumeAsFlow().onCompletion { cause -> if (cause != null) upstreamCancelled = true }
    }

    override suspend fun cachedModels(): AssistantModels? = cachedModels

    override suspend fun fetchModels(): AssistantModels = serverModels ?: throw DamailException.Http(500, null)

    override suspend fun threadSubject(threadId: String): String {
        subjectError?.let { throw it }
        return subject
    }

    override fun knownCited(messageId: Long): AssistantMessageRef? = null

    override suspend fun cited(messageId: Long): AssistantMessageRef = citations[messageId] ?: throw DamailException.Http(404, "not found")
}

class FakePreferences(initial: ModelSelection = ModelSelection()) : AssistantPreferences {
    val state = MutableStateFlow(initial)
    override val selection: Flow<ModelSelection> = state

    override suspend fun save(selection: ModelSelection) {
        state.value = selection
    }
}

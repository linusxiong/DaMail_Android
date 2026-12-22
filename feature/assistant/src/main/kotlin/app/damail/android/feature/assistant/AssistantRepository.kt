package app.damail.android.feature.assistant

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AssistantChatRequest
import app.damail.android.core.model.AssistantConversation
import app.damail.android.core.model.AssistantConversationList
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.AssistantModels
import app.damail.android.core.model.AssistantRenameRequest
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.AssistantApi
import app.damail.android.core.network.api.AssistantStream
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** What the assistant screens need from the data layer; [AssistantRepository] is the real implementation. */
interface AssistantGateway {
    /** The cached conversation list (null while never fetched); updates whenever the cache is written. */
    fun observeConversations(): Flow<List<AssistantConversationSummary>?>

    /** Fetches the list into the cache. Throws `DamailException`. */
    suspend fun refreshConversations()

    suspend fun rename(id: Long, title: String): String

    suspend fun delete(id: Long)

    suspend fun cachedConversation(id: Long): AssistantConversation?

    suspend fun fetchConversation(id: Long): AssistantConversation

    suspend fun saveConversation(conversation: AssistantConversation)

    /** The start of the last message as plain text, for the list; null when the conversation is neither cached nor reachable. */
    suspend fun excerpt(conversation: AssistantConversationSummary): String?

    fun chat(request: AssistantChatRequest): Flow<AssistantEvent>

    suspend fun cachedModels(): AssistantModels?

    suspend fun fetchModels(): AssistantModels

    suspend fun threadSubject(threadId: String): String

    suspend fun cited(messageId: Long): AssistantMessageRef

    /** The answer of an earlier [cited], for the first frame of a row; null when it was not asked yet. */
    fun knownCited(messageId: Long): AssistantMessageRef?
}

/**
 * Cache-first access to the AI assistant (ADR 0004). Cache keys: `assistant:conversations`,
 * `assistant:conversation:<id>`, `assistant:models`. JSON encoding and decoding of cache entries
 * runs on [io], never on the caller's (main) thread.
 */
class AssistantRepository(
    private val api: AssistantApi,
    private val mail: MailApi,
    private val stream: AssistantStream,
    private val cache: JsonCache,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> String = { Instant.now().toString() },
) : AssistantGateway {
    private val listLock = Mutex()
    private val excerptFetches = Semaphore(EXCERPT_FETCHES)
    private val citations = ConcurrentHashMap<Long, AssistantMessageRef>()

    // ---- conversation list ----

    /** The cached list; emits null while nothing is cached. Updates whenever the cache is written. */
    override fun observeConversations(): Flow<List<AssistantConversationSummary>?> =
        cache.observe(LIST_KEY, AssistantConversationList.serializer()).map { it?.items }.flowOn(io)

    /** Fetches the list and writes it to the cache (observers update). Throws `DamailException`. */
    override suspend fun refreshConversations() {
        val list = apiCall { api.conversations() }
        listLock.withLock { put(LIST_KEY, list, AssistantConversationList.serializer()) }
    }

    /**
     * Optimistic like the web: the list shows the new title at once and is restored if the server refuses.
     * Returns the title the server stored (trimmed and capped).
     */
    override suspend fun rename(id: Long, title: String): String {
        val before = updateList { list -> list.map { if (it.id == id) it.copy(title = title) else it } }
        val renamed =
            try {
                apiCall { api.rename(id, AssistantRenameRequest(title)) }.title.ifBlank { title }
            } catch (e: Exception) {
                restoreList(before)
                throw e
            }
        updateList { list -> list.map { if (it.id == id) it.copy(title = renamed) else it } }
        cachedConversation(id)?.let { saveConversation(it.copy(title = renamed)) }
        return renamed
    }

    /** Optimistic: the row disappears at once and comes back if the server refuses. */
    override suspend fun delete(id: Long) {
        val before = updateList { list -> list.filterNot { it.id == id } }
        try {
            apiCall { api.delete(id) }
        } catch (e: Exception) {
            restoreList(before)
            throw e
        }
        withContext(io) { cache.delete(conversationKey(id)) }
    }

    // ---- one conversation ----

    override suspend fun cachedConversation(id: Long): AssistantConversation? = withContext(io) {
        cache.get(conversationKey(id), AssistantConversation.serializer())
    }

    override suspend fun fetchConversation(id: Long): AssistantConversation {
        val conversation = apiCall { api.conversation(id) }
        put(conversationKey(id), conversation, AssistantConversation.serializer())
        return conversation
    }

    /** Stores what the chat screen shows so reopening the conversation is instant; the next fetch corrects any drift. */
    override suspend fun saveConversation(conversation: AssistantConversation) {
        put(conversationKey(conversation.id), conversation, AssistantConversation.serializer())
    }

    /**
     * The server's list has titles and times only, so the text comes from the conversation itself: the cached copy while it
     * is as new as the list says, otherwise a fetch (which also makes opening the conversation instant). At most
     * [EXCERPT_FETCHES] at a time: a screenful of rows asks at once. Offline, an outdated copy is better than nothing.
     */
    override suspend fun excerpt(conversation: AssistantConversationSummary): String? {
        val cached = cachedConversation(conversation.id)
        val current =
            if (cached != null && cached.updatedAt == conversation.updatedAt) {
                cached
            } else {
                try {
                    excerptFetches.withPermit { fetchConversation(conversation.id) }
                } catch (_: DamailException) {
                    cached
                }
            }
        return current?.let { withContext(io) { conversationExcerpt(it) } }
    }

    // ---- chat ----

    /**
     * Streams the answer. The conversation list in the cache follows the stream: the conversation moves
     * to the top as soon as the server names it, and takes the AI-generated title when that arrives.
     * The flow fails with `DamailException` like [AssistantStream.chat].
     */
    override fun chat(request: AssistantChatRequest): Flow<AssistantEvent> = stream.chat(request).onEach { event ->
        // Bookkeeping only: a cache problem must never break a running answer.
        try {
            when (event) {
                is AssistantEvent.Conversation -> upsertListEntry(event.id, event.title)
                is AssistantEvent.Title -> updateList { list -> list.map { if (it.id == event.id) it.copy(title = event.title) else it } }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    // ---- models ----

    override suspend fun cachedModels(): AssistantModels? = withContext(io) { cache.get(MODELS_KEY, AssistantModels.serializer()) }

    override suspend fun fetchModels(): AssistantModels {
        val models = apiCall { api.models() }
        put(MODELS_KEY, models, AssistantModels.serializer())
        return models
    }

    // ---- mail ----

    /** Subject of the thread a chat was opened for. Throws `DamailException` (404 when it is gone). */
    override suspend fun threadSubject(threadId: String): String = apiCall { mail.thread(threadId) }.subject

    /** Looks up a cited email (`[#123]`); remembered for the process lifetime. */
    override suspend fun cited(messageId: Long): AssistantMessageRef {
        citations[messageId]?.let { return it }
        return apiCall { api.message(messageId) }.also { citations[messageId] = it }
    }

    override fun knownCited(messageId: Long): AssistantMessageRef? = citations[messageId]

    // ---- internals ----

    private suspend fun upsertListEntry(id: Long, title: String) = updateList { list ->
        val existing = list.firstOrNull { it.id == id }
        listOf(AssistantConversationSummary(id, existing?.title ?: title, now())) + list.filterNot { it.id == id }
    }

    /** Read-modify-write of the cached list; skipped while the list was never fetched (the first fetch brings everything). */
    private suspend fun updateList(
        transform: (List<AssistantConversationSummary>) -> List<AssistantConversationSummary>,
    ): List<AssistantConversationSummary>? = listLock.withLock {
        val current = withContext(io) { cache.get(LIST_KEY, AssistantConversationList.serializer()) } ?: return@withLock null
        put(LIST_KEY, AssistantConversationList(transform(current.items)), AssistantConversationList.serializer())
        current.items
    }

    /** Puts back the list from before an optimistic change that the server refused. */
    private suspend fun restoreList(before: List<AssistantConversationSummary>?) {
        if (before == null) return
        withContext(NonCancellable) {
            listLock.withLock { put(LIST_KEY, AssistantConversationList(before), AssistantConversationList.serializer()) }
        }
    }

    private suspend fun <T> put(key: String, value: T, serializer: kotlinx.serialization.KSerializer<T>) {
        withContext(io) { cache.put(key, value, serializer) }
    }

    companion object {
        const val LIST_KEY = "assistant:conversations"
        const val MODELS_KEY = "assistant:models"
        private const val EXCERPT_FETCHES = 3

        fun conversationKey(id: Long) = "assistant:conversation:$id"
    }
}

/** Registered lazily in the shared graph; features never edit [AppGraph] itself. */
fun AppGraph.assistantRepository(): AssistantRepository = singleton {
    AssistantRepository(
        api = it.network.service(),
        mail = it.network.service(),
        stream = AssistantStream(it.network.streamingClient, it.json),
        cache = it.cache,
    )
}

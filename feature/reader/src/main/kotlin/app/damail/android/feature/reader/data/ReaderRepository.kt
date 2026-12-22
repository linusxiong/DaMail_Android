package app.damail.android.feature.reader.data

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.BatchResult
import app.damail.android.core.model.Folder
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpRequest
import app.damail.android.core.model.Label
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.LabelChange
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MessageAction
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.UnsubscribeResult
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.api.ReaderApi
import app.damail.android.core.network.api.TranslateOutcome
import app.damail.android.core.network.api.translateMessage
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/** What the thread view needs from the server and the cache; a fake stands in for it in ViewModel tests. */
interface ReaderRepository {
    /** The cached thread, decoded off the main thread. Null while nothing is cached. */
    fun observe(threadId: String): Flow<MailThread?>

    /** Fetches the thread and stores it; the observer emits the stored copy. Throws [DamailException]. */
    suspend fun refresh(threadId: String): MailThread

    /**
     * Puts a thread into the cache if it is not there yet, so that opening it does not wait for the network. A failure is
     * nobody's business: opening it asks again.
     */
    suspend fun prefetch(threadId: String)

    /** Writes a locally patched thread to the cache after a change the server confirmed. */
    suspend fun store(thread: MailThread)

    suspend fun act(ids: List<Long>, action: MessageAction, folderId: Long? = null): BatchResult

    suspend fun setLabels(messageId: Long, change: LabelChange): List<LabelBrief>

    suspend fun remindAt(messageId: Long, dueAtIso: String): FollowUpBrief

    suspend fun stopWaiting(messageId: Long): FollowUpBrief

    suspend fun clearFollowUp(messageId: Long)

    suspend fun translate(messageId: Long, force: Boolean): TranslateOutcome

    /** Queues a new AI analysis; completion arrives as a `messages.updated` event. */
    suspend fun reanalyze(messageId: Long)

    suspend fun unsubscribe(messageId: Long): UnsubscribeResult

    /** Folders of one mailbox, for "move to". */
    suspend fun folders(accountId: Long): List<Folder>

    /** What [folders] would answer according to the cache the mail list fills; null when it has none. */
    suspend fun cachedFolders(accountId: Long): List<Folder>?

    suspend fun labels(): List<Label>

    suspend fun cachedLabels(): List<Label>?
}

/**
 * Everything the thread view reads and writes. Cache-first (ADR 0004): [observe] emits the cached
 * thread, [refresh] fetches and writes it back, which the observer then sees. Writes go to the
 * server first; callers refresh afterwards so the cache holds the server's version.
 */
class NetworkReaderRepository(
    private val mail: MailApi,
    private val api: ReaderApi,
    private val cache: JsonCache,
    private val background: CoroutineDispatcher = Dispatchers.Default,
) : ReaderRepository {
    /** The cached thread; JSON decoding of large HTML bodies happens off the main thread. */
    override fun observe(threadId: String): Flow<MailThread?> = cache.observe(key(threadId), MailThread.serializer()).flowOn(background)

    /**
     * Fetches the thread and stores it. A 404 means it is gone (deleted elsewhere): the stale cache
     * entry is dropped and the [DamailException.Http] is rethrown.
     */
    override suspend fun refresh(threadId: String): MailThread {
        val thread =
            try {
                apiCall { mail.thread(threadId) }
            } catch (e: DamailException.Http) {
                if (e.status == NOT_FOUND) cache.delete(key(threadId))
                throw e
            }
        store(thread)
        return thread
    }

    override suspend fun prefetch(threadId: String) {
        if (withContext(background) { cache.get(key(threadId), MailThread.serializer()) } != null) return
        try {
            refresh(threadId)
        } catch (_: DamailException) {
            // Offline, or the thread is gone: opening it will tell.
        }
    }

    override suspend fun store(thread: MailThread) {
        withContext(background) { cache.put(key(thread.threadId), thread, MailThread.serializer()) }
    }

    override suspend fun act(ids: List<Long>, action: MessageAction, folderId: Long?): BatchResult =
        apiCall { api.messageBatch(MessageBatchRequest(ids, action.wire, folderId)) }

    override suspend fun setLabels(messageId: Long, change: LabelChange): List<LabelBrief> = apiCall { api.setLabels(messageId, change) }

    override suspend fun remindAt(messageId: Long, dueAtIso: String): FollowUpBrief = apiCall {
        api.setFollowUp(messageId, FollowUpRequest(dueAt = dueAtIso))
    }

    override suspend fun stopWaiting(messageId: Long): FollowUpBrief = apiCall { api.setFollowUp(messageId, FollowUpRequest(done = true)) }

    override suspend fun clearFollowUp(messageId: Long) {
        apiCall { api.clearFollowUp(messageId) }
    }

    override suspend fun translate(messageId: Long, force: Boolean): TranslateOutcome = api.translateMessage(messageId, force)

    /** Queues a new AI analysis; completion arrives as a `messages.updated` event. */
    override suspend fun reanalyze(messageId: Long) {
        apiCall { api.reanalyze(messageId) }
    }

    override suspend fun unsubscribe(messageId: Long): UnsubscribeResult = apiCall { api.unsubscribe(messageId) }

    /** Folders of one mailbox, for "move to". */
    override suspend fun folders(accountId: Long): List<Folder> = apiCall { mail.folders() }.filter { it.accountId == accountId }

    override suspend fun cachedFolders(accountId: Long): List<Folder>? = withContext(background) {
        cache.get(KEY_FOLDERS, ListSerializer(Folder.serializer()))?.filter { it.accountId == accountId }?.takeIf { it.isNotEmpty() }
    }

    override suspend fun labels(): List<Label> = apiCall { mail.labels() }

    override suspend fun cachedLabels(): List<Label>? = withContext(background) {
        cache.get(KEY_LABELS, ListSerializer(Label.serializer()))
    }

    companion object {
        private const val NOT_FOUND = 404

        /** Written by the mail list and only read here (docs/spec/architecture.md). */
        private const val KEY_FOLDERS = "folders"
        private const val KEY_LABELS = "labels"

        fun key(threadId: String) = "thread:$threadId"
    }
}

fun AppGraph.readerRepository(): ReaderRepository = singleton<ReaderRepository> {
    NetworkReaderRepository(it.network.service(), it.network.service(), it.cache)
}

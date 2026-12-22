package app.damail.android.feature.reader

import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.model.Address
import app.damail.android.core.model.AttachmentMeta
import app.damail.android.core.model.BatchResult
import app.damail.android.core.model.Folder
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.Insight
import app.damail.android.core.model.Label
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.LabelChange
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MessageAction
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.Sender
import app.damail.android.core.model.UnsubscribeResult
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.TranslateOutcome
import app.damail.android.feature.reader.data.AttachmentRepository
import app.damail.android.feature.reader.data.ReaderRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.io.File

/** Synthetic data only (example.com / local.test). */
internal fun message(
    id: Long,
    seen: Boolean = true,
    flagged: Boolean = false,
    folder: String = "INBOX",
    special: String? = "\\Inbox",
    account: Long = 1,
    from: String = "sender$id@example.com",
    html: String? = "<p>body $id</p>",
    insight: Insight? = null,
    attachments: List<AttachmentMeta> = emptyList(),
    labels: List<LabelBrief> = emptyList(),
) = MessageDetail(
    id = id,
    threadId = "t1",
    accountId = account,
    accountEmail = "me@local.test",
    folder = folder,
    folderSpecialUse = special,
    messageId = "<m$id@example.com>",
    subject = "Subject",
    from = Sender("Sender $id", from),
    to = listOf(Address(address = "me@local.test")),
    date = "2026-12-14T10:00:00Z",
    seen = seen,
    flagged = flagged,
    text = "text $id",
    html = html,
    insight = insight,
    attachments = attachments,
    labels = labels,
)

internal fun thread(vararg messages: MessageDetail) = MailThread(threadId = "t1", subject = "Subject", messages = messages.toList())

/** In-memory [CacheDao] for repository tests. */
internal class FakeCacheDao : CacheDao {
    val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

    override suspend fun get(key: String) = entries.value[key]

    override fun observe(key: String): Flow<CacheEntry?> = entries.map { it[key] }

    override suspend fun put(entry: CacheEntry) {
        entries.value = entries.value + (entry.key to entry)
    }

    override suspend fun delete(key: String) {
        entries.value = entries.value - key
    }

    override suspend fun deletePrefix(prefix: String) {
        entries.value = entries.value.filterKeys { !it.startsWith(prefix) }
    }

    override suspend fun deleteOlderThan(before: Long) {
        entries.value = entries.value.filterValues { it.updatedAt >= before }
    }

    override suspend fun clear() {
        entries.value = emptyMap()
    }
}

internal class FakeReader : ReaderRepository {
    val cache = MutableStateFlow<MailThread?>(null)
    var network: MailThread? = null
    var refreshError: DamailException? = null
    var refreshCount = 0
    val acted = mutableListOf<Triple<List<Long>, MessageAction, Long?>>()
    var actError: DamailException? = null
    val stored = mutableListOf<MailThread>()
    var translateOutcome: TranslateOutcome? = null
    var translateError: DamailException? = null
    val reanalyzed = mutableListOf<Long>()
    var labelResult: List<LabelBrief>? = null
    var labelError: DamailException? = null
    var followUpResult = FollowUpBrief(1)
    val remindCalls = mutableListOf<Pair<Long, String>>()
    var unsubscribeResult = UnsubscribeResult("one-click", "done", "Unsubscribed")
    var foldersResult: List<Folder> = emptyList()
    var foldersCached: List<Folder>? = null
    var labelsResult: List<Label> = emptyList()
    var labelsCached: List<Label>? = null
    var pickersError: DamailException? = null

    override fun observe(threadId: String): Flow<MailThread?> = cache

    override suspend fun refresh(threadId: String): MailThread {
        refreshCount++
        refreshError?.let { throw it }
        val fresh = network ?: throw DamailException.Network(java.io.IOException("offline"))
        cache.value = fresh
        return fresh
    }

    val prefetched = mutableListOf<String>()

    override suspend fun prefetch(threadId: String) {
        prefetched += threadId
    }

    override suspend fun store(thread: MailThread) {
        stored += thread
        cache.value = thread
    }

    override suspend fun act(ids: List<Long>, action: MessageAction, folderId: Long?): BatchResult {
        acted += Triple(ids, action, folderId)
        actError?.let { throw it }
        return BatchResult(updated = ids.size)
    }

    override suspend fun setLabels(messageId: Long, change: LabelChange): List<LabelBrief> {
        labelError?.let { throw it }
        return labelResult ?: emptyList()
    }

    override suspend fun remindAt(messageId: Long, dueAtIso: String): FollowUpBrief {
        remindCalls += messageId to dueAtIso
        return followUpResult
    }

    override suspend fun stopWaiting(messageId: Long) = FollowUpBrief(1, app.damail.android.core.model.FollowUpStatus.Done)

    override suspend fun clearFollowUp(messageId: Long) = Unit

    override suspend fun translate(messageId: Long, force: Boolean): TranslateOutcome {
        translateError?.let { throw it }
        return translateOutcome ?: error("no translate outcome")
    }

    override suspend fun reanalyze(messageId: Long) {
        reanalyzed += messageId
    }

    override suspend fun unsubscribe(messageId: Long) = unsubscribeResult

    override suspend fun folders(accountId: Long) = pickersError?.let { throw it } ?: foldersResult

    override suspend fun cachedFolders(accountId: Long) = foldersCached

    override suspend fun labels() = pickersError?.let { throw it } ?: labelsResult

    override suspend fun cachedLabels() = labelsCached
}

internal class FakeFiles : AttachmentRepository {
    var downloadError: DamailException? = null
    val downloads = mutableListOf<Triple<Long, Int, String?>>()
    val saved = mutableListOf<Pair<File, String>>()
    var saveResult = true
    var trimmed = 0
    lateinit var dir: File

    override suspend fun download(messageId: Long, index: Int, filename: String?): File {
        downloads += Triple(messageId, index, filename)
        downloadError?.let { throw it }
        return File(dir, filename ?: "attachment-${index + 1}").also { it.writeText("x") }
    }

    override suspend fun downloadSource(messageId: Long): File = File(dir, "message-$messageId.eml").also {
        it.writeText("Subject: x\r\n\r\nbody\r\n")
    }

    override suspend fun saveToDownloads(file: File, declaredType: String): Boolean {
        saved += file to declaredType
        return saveResult
    }

    override suspend fun trim(maxAgeMillis: Long) {
        trimmed++
    }
}

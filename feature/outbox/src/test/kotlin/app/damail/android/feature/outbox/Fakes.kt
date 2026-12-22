package app.damail.android.feature.outbox

import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.model.AccountSignature
import app.damail.android.core.model.Address
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftCreateRequest
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.model.DraftSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.RejectRequest
import app.damail.android.core.model.SendRequest
import app.damail.android.core.model.ThreadPage
import app.damail.android.core.network.api.DraftsApi
import app.damail.android.core.network.api.MailApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody

/** In-memory server: keeps the rows and records every action. */
internal class Server : DraftsApi {
    var rows = mutableListOf<DraftSummary>()
    val calls = mutableListOf<String>()
    var failList: Throwable? = null
    var failAction: Throwable? = null
    var listCalls = 0

    private fun row(id: Long) = rows.first { it.id == id }

    override suspend fun drafts(status: String?, limit: Int?): List<DraftSummary> {
        listCalls++
        failList?.let { throw it }
        val wanted = status?.split(',').orEmpty()
        return rows.filter { wanted.isEmpty() || it.status.name.lowercase() in wanted }
    }

    private fun summaryToDraft(s: DraftSummary) = Draft(id = s.id, accountId = s.accountId, status = s.status)

    private fun change(id: Long, status: DraftStatus?): Draft {
        failAction?.let { throw it }
        val old = row(id)
        if (status == null) rows.remove(old) else rows[rows.indexOf(old)] = old.copy(status = status)
        return summaryToDraft(old)
    }

    override suspend fun reject(id: Long, body: RejectRequest): Draft {
        calls += "reject $id ${body.reason}"
        return change(id, DraftStatus.Rejected)
    }

    override suspend fun cancel(id: Long): Draft {
        calls += "cancel $id"
        return change(id, DraftStatus.Draft)
    }

    override suspend fun send(id: Long, body: SendRequest): Draft {
        calls += "send $id ${body.revision}"
        return change(id, DraftStatus.Queued)
    }

    override suspend fun delete(id: Long) {
        calls += "delete $id"
        change(id, null)
    }

    override suspend fun draft(id: Long): Draft = error("unused")

    override suspend fun create(body: DraftCreateRequest): Draft = error("unused")

    override suspend fun update(id: Long, body: JsonObject): Draft = error("unused")

    override suspend fun upload(id: Long, file: MultipartBody.Part): Draft = error("unused")

    override suspend fun deleteAttachment(id: Long, index: Int): Draft = error("unused")

    override suspend fun contacts(query: String): List<Address> = emptyList()

    override suspend fun accountSignatures(): List<AccountSignature> = emptyList()
}

internal class MemoryDao : CacheDao {
    val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

    override suspend fun get(key: String) = entries.value[key]

    override fun observe(key: String): Flow<CacheEntry?> = entries.map { it[key] }

    override suspend fun put(entry: CacheEntry) {
        entries.value = entries.value + (entry.key to entry)
    }

    override suspend fun delete(key: String) = Unit

    override suspend fun deletePrefix(prefix: String) = Unit

    override suspend fun deleteOlderThan(before: Long) = Unit

    override suspend fun clear() = Unit
}

internal class NoMail : MailApi {
    override suspend fun accounts() = emptyList<app.damail.android.core.model.AccountSummary>()

    override suspend fun folders(): List<Folder> = emptyList()

    override suspend fun labels(): List<Label> = emptyList()

    override suspend fun stats() = MailStats()

    override suspend fun threads(view: String?, accountId: Long?, folderId: Long?, query: String?, cursor: String?, limit: Int?) =
        ThreadPage()

    override suspend fun thread(threadId: String): MailThread = error("unused")

    override suspend fun categories() = emptyList<app.damail.android.core.model.MailCategory>()
}

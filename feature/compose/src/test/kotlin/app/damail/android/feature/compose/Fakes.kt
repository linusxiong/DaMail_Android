package app.damail.android.feature.compose

import app.damail.android.core.data.cache.CacheDao
import app.damail.android.core.data.cache.CacheEntry
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.data.drafts.DraftRepository
import app.damail.android.core.model.AccountSignature
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Address
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftAttachment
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
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.api.DraftsApi
import app.damail.android.core.network.api.MailApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response

internal fun httpError(status: Int, message: String = "error"): HttpException =
    HttpException(Response.error<Any>(status, """{"error":"$message"}""".toResponseBody("application/json".toMediaType())))

internal class MemoryCacheDao : CacheDao {
    private val entries = MutableStateFlow<Map<String, CacheEntry>>(emptyMap())

    override suspend fun get(key: String): CacheEntry? = entries.value[key]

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

    override suspend fun deleteOlderThan(before: Long) = Unit

    override suspend fun clear() {
        entries.value = emptyMap()
    }
}

internal fun account(id: Long, email: String, enabled: Boolean = true) =
    AccountSummary(id = id, name = email.substringBefore('@'), email = email, enabled = enabled)

internal class FakeMailApi(var accounts: List<AccountSummary> = emptyList()) : MailApi {
    override suspend fun accounts() = accounts

    override suspend fun folders(): List<Folder> = emptyList()

    override suspend fun labels(): List<Label> = emptyList()

    override suspend fun stats() = MailStats()

    override suspend fun threads(view: String?, accountId: Long?, folderId: Long?, query: String?, cursor: String?, limit: Int?) =
        ThreadPage()

    override suspend fun thread(threadId: String): MailThread = error("unused")

    override suspend fun categories() = emptyList<app.damail.android.core.model.MailCategory>()
}

/** In-memory server: keeps drafts, bumps `revision` like the real one and records every call. */
internal class FakeDraftsApi : DraftsApi {
    val drafts = mutableMapOf<Long, Draft>()
    val calls = mutableListOf<String>()
    val patches = mutableListOf<JsonObject>()
    val sendRequests = mutableListOf<SendRequest>()
    val createRequests = mutableListOf<DraftCreateRequest>()
    var nextId = 100L
    var sendDelaySec = 10
    var signatures: List<AccountSignature> = emptyList()
    var failSend: Throwable? = null
    var failUpdate: Throwable? = null
    var onUpload: suspend (Draft) -> Draft = { it }
    var beforeCreate: suspend () -> Unit = {}

    fun put(draft: Draft) {
        drafts[draft.id] = draft
    }

    private fun get(id: Long) = drafts[id] ?: throw httpError(404, "not found")

    override suspend fun drafts(status: String?, limit: Int?): List<DraftSummary> = emptyList()

    override suspend fun draft(id: Long): Draft {
        calls += "GET $id"
        return get(id).copy(sendDelaySec = sendDelaySec)
    }

    override suspend fun create(body: DraftCreateRequest): Draft {
        calls += "POST"
        beforeCreate()
        createRequests += body
        val id = nextId++
        val draft = Draft(
            id = id,
            accountId = body.accountId ?: 1,
            status = DraftStatus.Draft,
            mode = body.mode,
            sourceMessageId = body.sourceMessageId,
            to = body.to?.let { listOf(Address(address = it)) }.orEmpty(),
            cc = body.cc?.let { listOf(Address(address = it)) }.orEmpty(),
            bcc = body.bcc?.let { listOf(Address(address = it)) }.orEmpty(),
            subject = body.subject ?: if (body.mode.name == "Reply") "Re: source" else "",
            body = body.body.orEmpty(),
            quoteText = if (body.mode.name == "Reply") "On a day, someone wrote:" else null,
        )
        drafts[id] = draft
        return draft
    }

    override suspend fun update(id: Long, body: JsonObject): Draft {
        calls += "PATCH $id"
        failUpdate?.let { throw it }
        patches += body
        val d = get(id)
        fun list(key: String) = (body[key] as? JsonArray)?.map { e ->
            val o = e as JsonObject
            Address(name = (o["name"] as? JsonPrimitive)?.contentOrNull, address = (o["address"] as JsonPrimitive).content)
        }
        val updated = d.copy(
            subject = (body["subject"] as? JsonPrimitive)?.content ?: d.subject,
            body = (body["body"] as? JsonPrimitive)?.content ?: d.body,
            bodyHtml = if (body["bodyHtml"] is JsonNull) null else (body["bodyHtml"] as? JsonPrimitive)?.content,
            bodyFormat = (body["bodyFormat"] as? JsonPrimitive)?.content ?: d.bodyFormat,
            to = list("to") ?: d.to,
            cc = list("cc") ?: d.cc,
            bcc = list("bcc") ?: d.bcc,
            revision = d.revision + 1,
            status = if (d.status == DraftStatus.Failed || d.status == DraftStatus.Rejected) DraftStatus.Draft else d.status,
        )
        drafts[id] = updated
        return updated
    }

    override suspend fun delete(id: Long) {
        calls += "DELETE $id"
        get(id)
        drafts.remove(id)
    }

    override suspend fun upload(id: Long, file: MultipartBody.Part): Draft {
        calls += "UPLOAD $id"
        val d = get(id)
        val name = file.headers?.get("Content-Disposition").orEmpty().substringAfter("filename=\"").substringBefore('"')
        val updated = d.copy(attachments = d.attachments + DraftAttachment("$id/$name", name, size = 3), revision = d.revision + 1)
        drafts[id] = updated
        return onUpload(updated)
    }

    override suspend fun deleteAttachment(id: Long, index: Int): Draft {
        calls += "DELETE_ATT $id/$index"
        val d = get(id)
        val updated = d.copy(attachments = d.attachments.filterIndexed { i, _ -> i != index }, revision = d.revision + 1)
        drafts[id] = updated
        return updated
    }

    override suspend fun send(id: Long, body: SendRequest): Draft {
        calls += "SEND $id"
        failSend?.let { throw it }
        sendRequests += body
        val d = get(id)
        if (body.revision != null && body.revision != d.revision) throw httpError(409, "draft changed")
        val updated = d.copy(status = DraftStatus.Queued, sendAt = body.sendAt ?: "2026-12-14T10:00:10.000Z")
        drafts[id] = updated
        return updated
    }

    override suspend fun cancel(id: Long): Draft {
        calls += "CANCEL $id"
        val updated = get(id).copy(status = DraftStatus.Draft, sendAt = null)
        drafts[id] = updated
        return updated
    }

    override suspend fun reject(id: Long, body: RejectRequest): Draft {
        calls += "REJECT $id ${body.reason}"
        val updated = get(id).copy(status = DraftStatus.Rejected, error = body.reason)
        drafts[id] = updated
        return updated
    }

    override suspend fun contacts(query: String): List<Address> = emptyList()

    override suspend fun accountSignatures(): List<AccountSignature> = signatures
}

internal fun repository(
    api: FakeDraftsApi,
    mail: FakeMailApi = FakeMailApi(listOf(account(1, "alice@local.test"), account(2, "bob@local.test"))),
) = DraftRepository(api, mail, JsonCache(MemoryCacheDao(), DamailJson), conflictRetryDelayMs = 0)

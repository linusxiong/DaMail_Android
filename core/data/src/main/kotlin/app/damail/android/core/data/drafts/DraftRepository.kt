package app.damail.android.core.data.drafts

import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.cache.JsonCache
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Address
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftCreateRequest
import app.damail.android.core.model.DraftFields
import app.damail.android.core.model.DraftSummary
import app.damail.android.core.model.RejectRequest
import app.damail.android.core.model.SendRequest
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.api.DraftsApi
import app.damail.android.core.network.api.MailApi
import app.damail.android.core.network.apiCall
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.MultipartBody

/**
 * Everything about drafts, shared by the composer and the outbox (neither feature module may depend on
 * the other). Cache keys follow ADR 0004: `drafts` is the outbox list, `accounts` the mailbox list the
 * composer's From picker reads before the network answers.
 */
class DraftRepository(
    private val api: DraftsApi,
    private val mail: MailApi,
    private val cache: JsonCache,
    private val conflictRetryDelayMs: Long = 150,
) {
    // ---- mailboxes, signatures, contacts ----

    suspend fun cachedAccounts(): List<AccountSummary>? = cache.get(ACCOUNTS_KEY, ACCOUNTS)

    suspend fun accounts(): List<AccountSummary> = apiCall { mail.accounts() }.also { cache.put(ACCOUNTS_KEY, it, ACCOUNTS) }

    /** Mailbox id to signature HTML, only for mailboxes that have one. Needs a web session (admin route). */
    suspend fun signatures(): Map<Long, String> = apiCall { api.accountSignatures() }
        .mapNotNull { a -> a.signatureHtml?.takeIf { it.isNotBlank() }?.let { a.id to it } }
        .toMap()

    suspend fun contacts(query: String): List<Address> = if (query.isBlank()) emptyList() else apiCall { api.contacts(query.trim()) }

    // ---- one draft ----

    suspend fun draft(id: Long): Draft = apiCall { api.draft(id) }

    suspend fun create(request: DraftCreateRequest): Draft = apiCall { api.create(request) }

    /**
     * Saves all editable fields. Another request on the same draft (an upload finishing) can land between
     * the server's read and write and make it answer 409; the save is idempotent, so it is repeated.
     */
    suspend fun update(id: Long, fields: DraftFields): Draft = retryConflict { apiCall { api.update(id, fields.toPatchJson()) } }

    suspend fun delete(id: Long) = apiCall { api.delete(id) }

    suspend fun upload(id: Long, source: UploadSource, onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> }): Draft {
        val part = MultipartBody.Part.createFormData("file", source.name, StreamingBody(source, onProgress))
        return apiCall { api.upload(id, part) }
    }

    suspend fun deleteAttachment(id: Long, index: Int): Draft = retryConflict { apiCall { api.deleteAttachment(id, index) } }

    /** Queues the draft. [revision] is the version the user reviewed; the server refuses when it changed since. */
    suspend fun send(id: Long, revision: Int? = null, sendAtIso: String? = null): Draft =
        apiCall { api.send(id, SendRequest(sendAt = sendAtIso, revision = revision)) }

    /** Undo for a queued mail, also cancels a scheduled one. The draft goes back to `draft`. */
    suspend fun cancel(id: Long): Draft = apiCall { api.cancel(id) }

    suspend fun reject(id: Long, reason: String?): Draft = apiCall {
        api.reject(id, RejectRequest(reason?.trim()?.takeIf { it.isNotEmpty() }))
    }

    // ---- outbox ----

    fun observeOutbox(): Flow<List<DraftSummary>?> = cache.observe(OUTBOX_KEY, OUTBOX)

    /**
     * Active drafts and the last few sent ones in one list. Two requests because "all" is capped at the
     * newest rows and an old pending approval must not be pushed out by recently sent mail.
     */
    suspend fun refreshOutbox(): List<DraftSummary> = coroutineScope {
        val active = async { apiCall { api.drafts(ACTIVE_STATUSES, ACTIVE_LIMIT) } }
        val sent = async { apiCall { api.drafts(DraftStatusNames.SENT, SENT_LIMIT) } }
        (active.await() + sent.await()).sortedByDescending { it.updatedAt }.also { cache.put(OUTBOX_KEY, it, OUTBOX) }
    }

    private suspend fun <T> retryConflict(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: DamailException.Http) {
                if (e.status != 409 || ++attempt >= CONFLICT_ATTEMPTS) throw e
                delay(conflictRetryDelayMs)
            }
        }
    }

    companion object {
        const val OUTBOX_KEY = "drafts"
        const val ACCOUNTS_KEY = "accounts"
        const val ACTIVE_STATUSES = "draft,pending,queued,sending,failed,rejected"
        const val ACTIVE_LIMIT = 200
        const val SENT_LIMIT = 20
        private const val CONFLICT_ATTEMPTS = 3
        private val ACCOUNTS = ListSerializer(AccountSummary.serializer())
        private val OUTBOX = ListSerializer(DraftSummary.serializer())
    }
}

private object DraftStatusNames {
    const val SENT = "sent"
}

fun AppGraph.draftRepository(): DraftRepository = singleton { g -> DraftRepository(g.network.service(), g.network.service(), g.cache) }

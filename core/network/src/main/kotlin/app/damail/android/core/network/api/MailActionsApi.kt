package app.damail.android.core.network.api

import app.damail.android.core.model.MailBatchResult
import app.damail.android.core.model.MarkReadRequest
import app.damail.android.core.model.MarkReadResult
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.SemanticSearchRequest
import app.damail.android.core.model.SemanticSearchResult
import app.damail.android.core.model.SyncResponse
import app.damail.android.core.model.ThreadBatchRequest
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path

/** List actions, AI search and manual sync (feature:mail). Reads live in [MailApi]. */
interface MailActionsApi {
    /** Per-thread batch actions; include `copyThreadIds` so merged copies are handled too. */
    @POST("api/v1/threads/batch")
    suspend fun threadsBatch(@Body body: ThreadBatchRequest): MailBatchResult

    /** Per-message batch actions (`junk`, `move`, …) for message ids. */
    @POST("api/v1/messages/batch")
    suspend fun messagesBatch(@Body body: MessageBatchRequest): MailBatchResult

    /** Marks everything unread in the given list scope as read. */
    @POST("api/v1/threads/mark-read")
    suspend fun markRead(@Body body: MarkReadRequest): MarkReadResult

    /** Natural-language search; calls the AI model twice server-side. */
    @POST("api/v1/search/semantic")
    suspend fun semanticSearch(@Body body: SemanticSearchRequest): SemanticSearchResult

    /** Session cookie only: the admin endpoints reject API keys. */
    @POST("api/admin/accounts/sync")
    suspend fun syncAll(): SyncResponse

    @POST("api/admin/accounts/{id}/sync")
    suspend fun syncAccount(@Path("id") accountId: Long): SyncResponse
}

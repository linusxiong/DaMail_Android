package app.damail.android.core.network.api

import app.damail.android.core.model.AccountSignature
import app.damail.android.core.model.Address
import app.damail.android.core.model.Draft
import app.damail.android.core.model.DraftCreateRequest
import app.damail.android.core.model.DraftSummary
import app.damail.android.core.model.RejectRequest
import app.damail.android.core.model.SendRequest
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/** Drafts, outbox and approvals (server/src/api/v1.ts). Shared by feature:compose and feature:outbox via DraftRepository. */
interface DraftsApi {
    /** [status] is a comma-separated list of statuses; the server returns at most 200 rows, newest update first. */
    @GET("api/v1/drafts")
    suspend fun drafts(@Query("status") status: String? = null, @Query("limit") limit: Int? = null): List<DraftSummary>

    /** The response also carries `sendDelaySec`, the server's undo window. */
    @GET("api/v1/drafts/{id}")
    suspend fun draft(@Path("id") id: Long): Draft

    @POST("api/v1/drafts")
    suspend fun create(@Body body: DraftCreateRequest): Draft

    /** [body] is [app.damail.android.core.model.DraftFields.toPatchJson]: explicit nulls matter. */
    @PATCH("api/v1/drafts/{id}")
    suspend fun update(@Path("id") id: Long, @Body body: JsonObject): Draft

    @DELETE("api/v1/drafts/{id}")
    suspend fun delete(@Path("id") id: Long)

    /** Multipart field `file`; the response is the whole draft with its new attachment list. */
    @Multipart
    @POST("api/v1/drafts/{id}/attachments")
    suspend fun upload(@Path("id") id: Long, @Part file: MultipartBody.Part): Draft

    @DELETE("api/v1/drafts/{id}/attachments/{index}")
    suspend fun deleteAttachment(@Path("id") id: Long, @Path("index") index: Int): Draft

    /** Queues the draft: it is sent at `sendAt` (now + delay unless scheduled) and can be cancelled until then. */
    @POST("api/v1/drafts/{id}/send")
    suspend fun send(@Path("id") id: Long, @Body body: SendRequest): Draft

    @POST("api/v1/drafts/{id}/cancel")
    suspend fun cancel(@Path("id") id: Long): Draft

    @POST("api/v1/drafts/{id}/reject")
    suspend fun reject(@Path("id") id: Long, @Body body: RejectRequest): Draft

    /** Recipient suggestions; an empty query returns nothing. */
    @GET("api/v1/contacts")
    suspend fun contacts(@Query("q") query: String): List<Address>

    /** Mailbox settings, read only for `signatureHtml` (session login only). */
    @GET("api/admin/accounts")
    suspend fun accountSignatures(): List<AccountSignature>
}

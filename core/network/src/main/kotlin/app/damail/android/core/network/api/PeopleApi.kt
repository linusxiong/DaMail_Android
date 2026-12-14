package app.damail.android.core.network.api

import app.damail.android.core.model.AliasBody
import app.damail.android.core.model.AliasResult
import app.damail.android.core.model.ContactPage
import app.damail.android.core.model.IgnoreBody
import app.damail.android.core.model.IgnoreResult
import app.damail.android.core.model.IgnoredSender
import app.damail.android.core.model.SubscriptionPage
import app.damail.android.core.model.SubscriptionUnsubscribeResult
import app.damail.android.core.model.UnignoreResult
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Contacts, the ignore list and subscriptions. The `/api/admin` calls only accept the session cookie. */
interface PeopleApi {
    /** [sort] is `count` (default), `recent` or `sent`; [ignored] = 1 lists only ignored contacts. Offset paging, [limit] up to 200. */
    @GET("api/admin/contacts")
    suspend fun contacts(
        @Query("q") query: String? = null,
        @Query("sort") sort: String? = null,
        @Query("ignored") ignored: Int? = null,
        @Query("limit") limit: Int? = null,
        @Query("offset") offset: Int? = null,
    ): ContactPage

    /** An empty alias removes the nickname. */
    @PUT("api/admin/contacts/{address}/alias")
    suspend fun setAlias(@Path("address") address: String, @Body body: AliasBody): AliasResult

    @GET("api/admin/ignored-senders")
    suspend fun ignoredSenders(): List<IgnoredSender>

    /** [IgnoreBody.pattern] is an address or `@domain` (subdomains included). */
    @POST("api/admin/ignored-senders")
    suspend fun ignore(@Body body: IgnoreBody): IgnoreResult

    @DELETE("api/admin/ignored-senders/{pattern}")
    suspend fun unignore(@Path("pattern") pattern: String): UnignoreResult

    /** 1-based [page]; [filter] is `all`, `ignored` or `unsubscribed`; [sort] is `count`, `openRate` or `lastDate`; [order] `asc` or `desc`. */
    @GET("api/v1/subscriptions")
    suspend fun subscriptions(
        @Query("days") days: Int,
        @Query("page") page: Int,
        @Query("pageSize") pageSize: Int,
        @Query("filter") filter: String,
        @Query("sort") sort: String? = null,
        @Query("order") order: String? = null,
    ): SubscriptionPage

    /** Unsubscribes from the list of this message (one-click, mail or web page depending on what the sender offers). */
    @POST("api/v1/messages/{id}/unsubscribe")
    suspend fun unsubscribe(@Path("id") messageId: Long): SubscriptionUnsubscribeResult
}

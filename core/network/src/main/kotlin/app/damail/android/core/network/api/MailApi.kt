package app.damail.android.core.network.api

import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.Folder
import app.damail.android.core.model.Label
import app.damail.android.core.model.MailCategory
import app.damail.android.core.model.MailStats
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.ThreadPage
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Shared read endpoints used by several features. Feature-specific endpoints go in their own
 * interface file in this package (one file per feature area, see docs/spec/architecture.md).
 */
interface MailApi {
    @GET("api/v1/accounts")
    suspend fun accounts(): List<AccountSummary>

    @GET("api/v1/folders")
    suspend fun folders(): List<Folder>

    @GET("api/v1/labels")
    suspend fun labels(): List<Label>

    @GET("api/v1/stats")
    suspend fun stats(): MailStats

    @GET("api/v1/threads")
    suspend fun threads(
        @Query("view") view: String? = null,
        @Query("account") accountId: Long? = null,
        @Query("folder") folderId: Long? = null,
        @Query("q") query: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): ThreadPage

    @GET("api/v1/threads/{id}")
    suspend fun thread(@Path("id") threadId: String): MailThread

    /** Built-in AI categories; `name` is localized by the server. */
    @GET("api/v1/categories")
    suspend fun categories(): List<MailCategory>
}

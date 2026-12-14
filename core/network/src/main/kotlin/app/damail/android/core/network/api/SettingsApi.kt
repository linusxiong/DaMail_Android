package app.damail.android.core.network.api

import app.damail.android.core.model.OkResponse
import app.damail.android.core.model.SyncAllResult
import app.damail.android.core.model.UpdateStatus
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Endpoints behind the settings screens. Reading mailboxes uses the shared `MailApi.accounts()`,
 * the language uses `AuthApi.setLocale()`. The admin endpoints accept the session cookie only.
 */
interface SettingsApi {
    /** Starts a sync of one mailbox and returns immediately; progress arrives as `account.status` events. */
    @POST("api/admin/accounts/{id}/sync")
    suspend fun syncAccount(@Path("id") accountId: Long): OkResponse

    /** Polls every mailbox and returns when done (can take a while). */
    @POST("api/admin/accounts/sync")
    suspend fun syncAll(): SyncAllResult

    /** [refresh] = 1 asks the server to look at GitHub again (at most once a minute). */
    @GET("api/admin/updates")
    suspend fun updates(@Query("refresh") refresh: Int? = null): UpdateStatus
}

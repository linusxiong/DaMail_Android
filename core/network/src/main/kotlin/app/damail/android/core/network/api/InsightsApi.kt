package app.damail.android.core.network.api

import app.damail.android.core.model.Analytics
import app.damail.android.core.model.GenerateReportBody
import app.damail.android.core.model.OkResponse
import app.damail.android.core.model.PendingDraft
import app.damail.android.core.model.Report
import app.damail.android.core.model.ReportSummary
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Analytics and daily/weekly reports. Reading works with a session or an API key that sees every
 * mailbox; generating and deleting reports are `/api/admin` calls and need the session cookie.
 */
interface InsightsApi {
    /** [days] is one of 7, 30, 90, 365. */
    @GET("api/v1/analytics")
    suspend fun analytics(@Query("days") days: Int): Analytics

    /** [kind] is `daily` or `weekly`; null returns both, newest period first. */
    @GET("api/v1/reports")
    suspend fun reports(@Query("kind") kind: String? = null, @Query("limit") limit: Int? = null): List<ReportSummary>

    @GET("api/v1/reports/{id}")
    suspend fun report(@Path("id") id: Long): Report

    /** Creates or replaces the report of the period that contains `date`. Can take a while (AI brief). */
    @POST("api/admin/reports/generate")
    suspend fun generateReport(@Body body: GenerateReportBody): Report

    @DELETE("api/admin/reports/{id}")
    suspend fun deleteReport(@Path("id") id: Long): OkResponse

    /** Replies written by AI that wait for the user's approval (the overview only counts them). */
    @GET("api/v1/drafts")
    suspend fun pendingDrafts(@Query("status") status: String = "pending"): List<PendingDraft>
}

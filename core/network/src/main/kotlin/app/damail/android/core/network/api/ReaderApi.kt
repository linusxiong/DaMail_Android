package app.damail.android.core.network.api

import app.damail.android.core.model.BatchResult
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpRequest
import app.damail.android.core.model.LabelBrief
import app.damail.android.core.model.LabelChange
import app.damail.android.core.model.MessageBatchRequest
import app.damail.android.core.model.OkResponse
import app.damail.android.core.model.QueuedResponse
import app.damail.android.core.model.TranslateRequest
import app.damail.android.core.model.Translation
import app.damail.android.core.model.UnsubscribeResult
import app.damail.android.core.network.DamailJson
import app.damail.android.core.network.apiCall
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

/**
 * Endpoints of the thread view. Reading the thread itself is `MailApi.thread`; attachments and the
 * original source (`GET /api/v1/messages/:id/raw`) are streamed to files with the shared OkHttp client
 * (the reader's AttachmentRepository), not through Retrofit.
 */
interface ReaderApi {
    /** Read/unread, star, archive, trash, junk, move (needs `folderId`), delete, needs-reply dismissal. */
    @POST("api/v1/messages/batch")
    suspend fun messageBatch(@Body body: MessageBatchRequest): BatchResult

    @PUT("api/v1/messages/{id}/labels")
    suspend fun setLabels(@Path("id") messageId: Long, @Body body: LabelChange): List<LabelBrief>

    @PUT("api/v1/messages/{id}/follow-up")
    suspend fun setFollowUp(@Path("id") messageId: Long, @Body body: FollowUpRequest): FollowUpBrief

    @DELETE("api/v1/messages/{id}/follow-up")
    suspend fun clearFollowUp(@Path("id") messageId: Long): OkResponse

    /** Use [translateMessage]: a 503 carries `Retry-After`, which only a raw [Response] exposes. */
    @POST("api/v1/messages/{id}/translate")
    suspend fun translate(@Path("id") messageId: Long, @Body body: TranslateRequest): Response<Translation>

    @POST("api/v1/messages/{id}/reanalyze")
    suspend fun reanalyze(@Path("id") messageId: Long): QueuedResponse

    @POST("api/v1/messages/{id}/unsubscribe")
    suspend fun unsubscribe(@Path("id") messageId: Long): UnsubscribeResult
}

/** Result of asking the server to translate a message. */
sealed interface TranslateOutcome {
    data class Done(val translation: Translation) : TranslateOutcome

    /** The AI queue is full (503). Try again after [retryAfterSeconds]; [message] is the server's localized text. */
    data class Busy(val retryAfterSeconds: Int, val message: String?) : TranslateOutcome
}

@Serializable
private data class ErrorText(val error: String? = null)

/** Translates (or fetches the saved translation of) a message; maps the AI-busy 503 to [TranslateOutcome.Busy]. */
suspend fun ReaderApi.translateMessage(messageId: Long, force: Boolean): TranslateOutcome = apiCall {
    val response = translate(messageId, TranslateRequest(force))
    when {
        response.isSuccessful -> TranslateOutcome.Done(response.body() ?: throw SerializationException("empty translation"))

        response.code() == 503 ->
            TranslateOutcome.Busy(
                retryAfterSeconds = parseRetryAfter(response.headers()["Retry-After"]),
                message =
                runCatching { response.errorBody()?.string() }
                    .getOrNull()
                    ?.let { runCatching { DamailJson.decodeFromString(ErrorText.serializer(), it).error }.getOrNull() },
            )

        else -> throw HttpException(response)
    }
}

/** `Retry-After` is a number of seconds (the server sends 30). Anything else falls back to 30, capped at 5 minutes. */
fun parseRetryAfter(header: String?): Int =
    (header?.trim()?.toIntOrNull() ?: DEFAULT_RETRY_AFTER_SECONDS).coerceIn(1, MAX_RETRY_AFTER_SECONDS)

private const val DEFAULT_RETRY_AFTER_SECONDS = 30
private const val MAX_RETRY_AFTER_SECONDS = 300

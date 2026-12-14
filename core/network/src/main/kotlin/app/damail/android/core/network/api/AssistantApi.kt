package app.damail.android.core.network.api

import app.damail.android.core.model.AssistantConversation
import app.damail.android.core.model.AssistantConversationList
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.AssistantModels
import app.damail.android.core.model.AssistantRenameRequest
import app.damail.android.core.model.AssistantRenamed
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * AI assistant REST endpoints. They live under the `/api/admin` routes, which only accept the session cookie
 * (an API key gets 401). The chat itself is a streaming POST, see [AssistantStream].
 */
interface AssistantApi {
    /** Channels with their models, and the model the assistant uses by default. */
    @GET("api/admin/assistant/models")
    suspend fun models(): AssistantModels

    /** Newest first, at most 200. */
    @GET("api/admin/assistant/conversations")
    suspend fun conversations(): AssistantConversationList

    @GET("api/admin/assistant/conversations/{id}")
    suspend fun conversation(@Path("id") id: Long): AssistantConversation

    /** Title is trimmed and capped at 60 characters by the server. */
    @PATCH("api/admin/assistant/conversations/{id}")
    suspend fun rename(@Path("id") id: Long, @Body body: AssistantRenameRequest): AssistantRenamed

    /** Answers `{"ok": true}`, ignored. */
    @DELETE("api/admin/assistant/conversations/{id}")
    suspend fun delete(@Path("id") id: Long)

    /**
     * A message cited by an answer (`[#123]`); only used to find its `threadId`.
     * `format=text` drops the HTML body so the response stays small.
     */
    @GET("api/v1/messages/{id}")
    suspend fun message(@Path("id") id: Long, @Query("format") format: String = "text"): AssistantMessageRef
}

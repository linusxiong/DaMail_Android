package app.damail.android.core.network.api

import app.damail.android.core.model.AssistantChatRequest
import app.damail.android.core.model.AssistantEvent
import app.damail.android.core.model.AssistantUsage
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.PLACEHOLDER_BASE_URL
import app.damail.android.core.network.toDamailException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * `POST /api/admin/assistant/chat`: the answer arrives as Server-Sent Events, each `data:` block one
 * JSON object whose `type` discriminates (see [parseAssistantEvent]).
 *
 * The returned flow
 * - emits every event in order and never drops one (unlimited buffer: a slow collector must not lose text);
 * - completes normally when the server closes the stream, with or without a `done` event;
 * - fails with [DamailException] when the request is rejected (non-2xx, with the server's localized
 *   `error`) or the connection breaks;
 * - cancels the HTTP call when the collector is cancelled, which is how "stop generating" works: the
 *   server notices the abort and saves the partial answer.
 *
 * @param client the instance client with cookie jar and URL rewriting (`DamailNetwork.streamingClient`).
 */
class AssistantStream(client: OkHttpClient, private val json: Json) {
    // The server sends no keep-alive pings on this stream, and a model can think for a long time
    // before the first token, so the usual 60 s SSE watchdog would cut healthy answers.
    private val client: OkHttpClient =
        client
            .newBuilder()
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()

    fun chat(request: AssistantChatRequest): Flow<AssistantEvent> = callbackFlow {
        val body = json.encodeToString(AssistantChatRequest.serializer(), request).toRequestBody(JSON)
        val httpRequest =
            Request
                .Builder()
                .url("${PLACEHOLDER_BASE_URL}api/admin/assistant/chat")
                .header("Accept", "text/event-stream")
                .post(body)
                .build()
        val listener =
            object : EventSourceListener() {
                override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                    parseAssistantEvent(json, data)?.let { trySend(it) }
                }

                override fun onClosed(eventSource: EventSource) {
                    close()
                }

                override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                    close(failure(t, response))
                }
            }
        val source = EventSources.createFactory(client).newEventSource(httpRequest, listener)
        awaitClose { source.cancel() }
    }.buffer(Channel.UNLIMITED)

    private fun failure(t: Throwable?, response: Response?): Throwable {
        if (response != null && !response.isSuccessful) {
            val text = errorText(response)
            return if (response.code == 401) DamailException.Unauthorized(text) else DamailException.Http(response.code, text)
        }
        return when (t) {
            is IOException -> t.toDamailException()
            null -> DamailException.Network(IOException("assistant stream failed"))
            else -> DamailException.Protocol(t)
        }
    }

    /** The server's localized `{"error": "..."}`; the body is read here because okhttp-sse closes it afterwards. */
    private fun errorText(response: Response): String? {
        val raw = runCatching { response.peekBody(ERROR_BODY_LIMIT).string() }.getOrNull() ?: return null
        return runCatching { json.parseToJsonElement(raw).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        const val READ_TIMEOUT_SECONDS = 300L
        const val ERROR_BODY_LIMIT = 8L * 1024
    }
}

/**
 * Decodes one SSE `data:` payload. Returns null for payloads that are not a JSON object, for unknown
 * `type`s (newer servers) and for events with missing required fields: a stream must survive all of them.
 */
internal fun parseAssistantEvent(json: Json, data: String): AssistantEvent? {
    val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null

    fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull

    fun JsonObject.long(key: String) = this[key]?.jsonPrimitive?.longOrNull

    return when (obj.str("type")) {
        "conversation" -> obj.long("id")?.let { AssistantEvent.Conversation(it, obj.str("title").orEmpty()) }

        "title" -> obj.long("id")?.let { AssistantEvent.Title(it, obj.str("title").orEmpty()) }

        "model" -> obj.str("model")?.let { AssistantEvent.Model(it, obj.str("channelName")) }

        "thinking" -> AssistantEvent.Thinking(obj.str("delta").orEmpty())

        "text" -> AssistantEvent.Text(obj.str("delta").orEmpty())

        "tool" -> obj.str("id")?.let { AssistantEvent.ToolStart(it, obj.str("name").orEmpty(), obj.str("label").orEmpty()) }

        "tool_done" ->
            obj.str("id")?.let {
                AssistantEvent.ToolDone(
                    id = it,
                    ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false,
                    summary = obj.str("summary").orEmpty(),
                    draftId = obj.long("draftId"),
                )
            }

        "usage" ->
            runCatching { json.decodeFromJsonElement(AssistantUsage.serializer(), obj) }
                .getOrNull()
                ?.let { AssistantEvent.Usage(it) }

        "error" -> AssistantEvent.Error(obj.str("message").orEmpty())

        "done" -> AssistantEvent.Done

        else -> null
    }
}

package app.damail.android.core.network

import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.LiveEvent
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException

/**
 * One connection to GET /api/v1/events. The flow completes with an exception when the stream
 * breaks; reconnection policy lives in core:data (LiveEvents).
 */
class LiveEventSource internal constructor(private val client: OkHttpClient, private val json: Json) {
    fun connect(userId: Long): Flow<LiveEvent> = callbackFlow {
        val request =
            Request
                .Builder()
                .url("${PLACEHOLDER_BASE_URL}api/v1/events?userId=$userId")
                .header("Accept", "text/event-stream")
                .build()
        val listener =
            object : EventSourceListener() {
                override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                    parse(type, data)?.let { trySend(it) }
                }

                override fun onClosed(eventSource: EventSource) {
                    close(IOException("event stream closed"))
                }

                override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                    val error =
                        when {
                            t is GateSignal -> DamailException.Gated(t.info)
                            response?.code == 401 || response?.code == 409 -> DamailException.Unauthorized()
                            else -> t ?: IOException("event stream failed: ${response?.code}")
                        }
                    close(error)
                }
            }
        val source = EventSources.createFactory(client).newEventSource(request, listener)
        awaitClose { source.cancel() }
    }

    private fun parse(type: String?, data: String): LiveEvent? {
        if (type == "ready") return LiveEvent.Ready
        if (type == null || type == "ping") return null
        val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
        fun JsonObject.long(key: String) = this[key]?.jsonPrimitive?.longOrNull ?: 0L

        fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull
        return when (type) {
            "messages.new" -> LiveEvent.NewMessages(obj.long("accountId"), obj.long("folderId"), obj.long("count").toInt())

            "messages.updated" -> LiveEvent.MessagesUpdated(obj.long("accountId"), obj.long("folderId"))

            "account.status" ->
                LiveEvent.AccountStatusChanged(
                    obj.long("accountId"),
                    AccountStatus.entries.firstOrNull { it.name.equals(obj.str("status"), ignoreCase = true) } ?: AccountStatus.Unknown,
                    obj.str("error"),
                )

            "drafts.updated" -> LiveEvent.DraftsUpdated(obj.long("accountId"), obj.long("draftId"), obj.str("status").orEmpty())

            "followups.updated" -> LiveEvent.FollowUpsUpdated(obj.long("accountId"))

            else -> null
        }
    }
}

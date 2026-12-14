package app.damail.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * AI assistant DTOs mirrored from the DaMail web client (web/src/components/assistant/types.ts) and the
 * server (server/src/db/schema.ts, services/assistant.ts). The persisted message shape only ever grows
 * new optional fields on the server, so every field beyond role/content is optional here.
 */

@Serializable
enum class AssistantRole {
    @SerialName("user")
    User,

    @SerialName("assistant")
    Assistant,
}

/** Thinking effort the chat request may carry. Wire values are the lower-case names. */
@Serializable
enum class AssistantEffort(val wire: String) {
    @SerialName("low")
    Low("low"),

    @SerialName("medium")
    Medium("medium"),

    @SerialName("high")
    High("high"),

    @SerialName("xhigh")
    XHigh("xhigh"),

    @SerialName("max")
    Max("max"),
    ;

    companion object {
        fun fromWire(value: String?): AssistantEffort? = entries.firstOrNull { it.wire == value }
    }
}

@Serializable
enum class AssistantStepStatus {
    @SerialName("running")
    Running,

    @SerialName("ok")
    Ok,

    @SerialName("error")
    Error,
}

/** One tool call of an answer ("Search mail: …"). [label] and [summary] are localized by the server. */
@Serializable
data class AssistantStep(
    val id: String,
    val label: String = "",
    val status: AssistantStepStatus = AssistantStepStatus.Ok,
    val summary: String? = null,
    /** Set when the step created a draft that waits for approval in the outbox. */
    val draftId: Long? = null,
)

/** Token and timing totals of one answer. */
@Serializable
data class AssistantUsage(
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val cacheReadTokens: Long = 0,
    val cost: Double? = null,
    val durationMs: Long = 0,
    val rounds: Int = 0,
    val genMs: Long? = null,
    val ttftMs: Long? = null,
)

/** The mail thread the user was looking at when asking (user messages only). */
@Serializable
data class AssistantContext(val threadId: String, val subject: String = "")

@Serializable
data class AssistantMessage(
    val role: AssistantRole = AssistantRole.Assistant,
    val content: String = "",
    val context: AssistantContext? = null,
    val steps: List<AssistantStep> = emptyList(),
    /** Localized failure text. [ASSISTANT_STOPPED] is the marker for "stopped by the user" (not a failure). */
    val error: String? = null,
    val model: String? = null,
    val channelName: String? = null,
    val thinking: String? = null,
    val thinkingMs: Long? = null,
    val usage: AssistantUsage? = null,
)

/**
 * The server stores this exact (Chinese) text as `error` / step summary when an answer was stopped,
 * regardless of locale; clients translate it for display (web does the same).
 */
const val ASSISTANT_STOPPED = "已停止"

/** GET /api/admin/assistant/conversations → `items`. */
@Serializable
data class AssistantConversationSummary(val id: Long, val title: String = "", val updatedAt: String = "")

@Serializable
data class AssistantConversationList(val items: List<AssistantConversationSummary> = emptyList())

/** GET /api/admin/assistant/conversations/:id */
@Serializable
data class AssistantConversation(
    val id: Long,
    val title: String = "",
    val messages: List<AssistantMessage> = emptyList(),
    val updatedAt: String = "",
)

/** PATCH /api/admin/assistant/conversations/:id body. */
@Serializable
data class AssistantRenameRequest(val title: String)

/** PATCH response. */
@Serializable
data class AssistantRenamed(val id: Long, val title: String = "")

/** A model channel configured on the server (the app never sees keys). */
@Serializable
data class AssistantChannel(
    val id: String,
    val name: String = "",
    /** `anthropic`, `openai` or `openai-responses`; decides which efforts the channel accepts. */
    val provider: String = "anthropic",
    val models: List<String> = emptyList(),
)

/** The model the assistant uses when the request does not pick one. */
@Serializable
data class AssistantModelDefault(
    val channelId: String? = null,
    val model: String = "",
    val provider: String = "anthropic",
    val effort: AssistantEffort? = null,
)

/** GET /api/admin/assistant/models */
@Serializable
data class AssistantModels(
    val channels: List<AssistantChannel> = emptyList(),
    val default: AssistantModelDefault = AssistantModelDefault(),
)

/** `context` of the chat request: the server reads the subject from its own database. */
@Serializable
data class AssistantChatContext(val threadId: String)

/** POST /api/admin/assistant/chat body. Null fields are omitted; omitted model fields mean "server default". */
@Serializable
data class AssistantChatRequest(
    val content: String,
    val conversationId: Long? = null,
    val channelId: String? = null,
    val model: String? = null,
    val effort: AssistantEffort? = null,
    val context: AssistantChatContext? = null,
)

/** The subset of GET /api/v1/messages/:id the assistant needs to open a cited email. */
@Serializable
data class AssistantMessageRef(
    val id: Long,
    val threadId: String,
    val subject: String = "",
    val from: Sender = Sender(),
    val date: String = "",
)

/**
 * Events of the chat SSE stream (`data: <json>` blocks, `type` discriminates). Order on the wire:
 * `conversation`, [`title`], `model`, then any mix of `thinking` / `text` / `tool` / `tool_done`, `usage`,
 * and finally `done` (or `error` first). The stream may also simply end without `done`.
 */
sealed interface AssistantEvent {
    /** First event: the conversation the answer belongs to (new conversations get their id and placeholder title here). */
    data class Conversation(val id: Long, val title: String) : AssistantEvent

    /** AI-generated title of a new conversation, usually arrives while the answer streams. */
    data class Title(val id: Long, val title: String) : AssistantEvent

    data class Model(val model: String, val channelName: String?) : AssistantEvent

    data class Thinking(val delta: String) : AssistantEvent

    data class Text(val delta: String) : AssistantEvent

    data class ToolStart(val id: String, val name: String, val label: String) : AssistantEvent

    data class ToolDone(val id: String, val ok: Boolean, val summary: String, val draftId: Long?) : AssistantEvent

    data class Usage(val usage: AssistantUsage) : AssistantEvent

    /** The answer failed; the stream still ends normally afterwards. [message] is localized by the server. */
    data class Error(val message: String) : AssistantEvent

    data object Done : AssistantEvent
}

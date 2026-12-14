package app.damail.android.core.model

import kotlinx.serialization.Serializable

/*
 * Request and response bodies of the reading endpoints (docs/spec/api.md, "阅读"). The thread and
 * message DTOs themselves live in Mail.kt because the list and the reader share them.
 */

/** Actions accepted by POST /api/v1/messages/batch. [wire] is the exact server string. */
enum class MessageAction(val wire: String) {
    Read("read"),
    Unread("unread"),
    Star("star"),
    Unstar("unstar"),
    Archive("archive"),
    Trash("trash"),
    Inbox("inbox"),
    Junk("junk"),
    Move("move"),
    Delete("delete"),
    DismissNeedsReply("dismiss_needs_reply"),
    RestoreNeedsReply("restore_needs_reply"),
}

/** POST /api/v1/messages/batch */
@Serializable
data class MessageBatchRequest(val ids: List<Long>, val action: String, val folderId: Long? = null)

/** Response of the batch endpoints; which counters are present depends on the action. */
@Serializable
data class BatchResult(
    val updated: Int = 0,
    val moved: Int = 0,
    val deleted: Int = 0,
    val destination: String? = null,
    val ids: List<Long> = emptyList(),
)

/** PUT /api/v1/messages/:id/labels — manual changes win over AI re-analysis. */
@Serializable
data class LabelChange(val add: List<Long>? = null, val remove: List<Long>? = null)

/** PUT /api/v1/messages/:id/follow-up — either a reminder time (ISO-8601) or `done`. */
@Serializable
data class FollowUpRequest(val dueAt: String? = null, val done: Boolean? = null)

/** POST /api/v1/messages/:id/translate */
@Serializable
data class TranslateRequest(val force: Boolean = false)

/** POST /api/v1/messages/:id/reanalyze answers 202 `{queued: true}`; the result arrives as `messages.updated`. */
@Serializable
data class QueuedResponse(val queued: Boolean = false)

/**
 * POST /api/v1/messages/:id/unsubscribe. [method] is `one-click | mailto | link`, [status] is
 * `done | unconfirmed | opened`; [message] is localized by the server. [url] is set for `link`.
 */
@Serializable
data class UnsubscribeResult(
    val method: String,
    val status: String,
    val message: String = "",
    val url: String? = null,
    val draftId: Long? = null,
)

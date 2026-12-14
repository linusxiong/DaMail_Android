package app.damail.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Mail list actions, search and sync DTOs (feature:mail). Mirrors web/src/api.ts and
 * server/src/api/v1.ts; the zod schemas there are the exact request bodies.
 */

/** Actions accepted by POST /api/v1/threads/batch. */
@Serializable
enum class ThreadAction {
    @SerialName("read")
    Read,

    @SerialName("unread")
    Unread,

    @SerialName("star")
    Star,

    @SerialName("unstar")
    Unstar,

    @SerialName("archive")
    Archive,

    @SerialName("inbox")
    Inbox,

    /** Move to the Trash folder (recoverable). */
    @SerialName("trash")
    Trash,

    /** Permanently delete; the server only touches messages already in Trash. */
    @SerialName("delete")
    Delete,

    @SerialName("dismiss_needs_reply")
    DismissNeedsReply,

    @SerialName("restore_needs_reply")
    RestoreNeedsReply,
}

/** POST /api/v1/threads/batch */
@Serializable
data class ThreadBatchRequest(val threadIds: List<String>, val action: ThreadAction)

/** Response of the batch endpoints; which counters are present depends on the action. */
@Serializable
data class MailBatchResult(
    val updated: Int = 0,
    val moved: Int = 0,
    val deleted: Int = 0,
    val destination: String? = null,
    val ids: List<Long> = emptyList(),
)

/** POST /api/v1/messages/batch (used for actions the thread endpoint lacks, e.g. `junk`). */
@Serializable
data class MessageBatchRequest(val ids: List<Long>, val action: String, val folderId: Long? = null)

/** POST /api/v1/threads/mark-read: the same filter fields as the thread list. */
@Serializable
data class MarkReadRequest(val view: String? = null, val account: Long? = null, val folder: Long? = null, val q: String? = null)

@Serializable
data class MarkReadResult(val updated: Int = 0)

/** GET /api/v1/categories. [name] is localized by the server (`x-damail-locale`). */
@Serializable
data class MailCategory(
    val key: String,
    val name: String = "",
    val description: String = "",
    val i18n: Map<String, CategoryText> = emptyMap(),
    /** Preset color name (blue, green, …) or a `#rrggbb` value. */
    val color: String = "",
    val builtin: Boolean = true,
)

@Serializable
data class CategoryText(val name: String = "", val description: String = "")

/** POST /api/v1/search/semantic */
@Serializable
data class SemanticSearchRequest(val q: String, val limit: Int? = null)

/** One result of AI search. */
@Serializable
data class SemanticItem(
    val id: Long,
    val threadId: String,
    val accountId: Long = 0,
    val accountEmail: String = "",
    val folder: String = "",
    val subject: String = "",
    val fromName: String? = null,
    val fromAddress: String? = null,
    val date: String = "",
    val snippet: String = "",
    val seen: Boolean = true,
    val flagged: Boolean = false,
    val hasAttachments: Boolean = false,
    val category: String? = null,
    val priority: Priority? = null,
    val summary: String? = null,
    val reason: String = "",
)

@Serializable
enum class SemanticRelaxed {
    @SerialName("none")
    None,

    @SerialName("keywords")
    Keywords,

    @SerialName("filters")
    Filters,
}

@Serializable
data class SemanticSearchResult(
    val intent: String = "",
    /** Search-syntax filters the model derived, space separated. */
    val filters: String = "",
    val keywords: List<List<String>> = emptyList(),
    val relaxed: SemanticRelaxed = SemanticRelaxed.None,
    val candidates: Int = 0,
    val items: List<SemanticItem> = emptyList(),
)

/** POST /api/admin/accounts/sync and /api/admin/accounts/:id/sync */
@Serializable
data class SyncResponse(val ok: Boolean = true, val count: Int? = null)

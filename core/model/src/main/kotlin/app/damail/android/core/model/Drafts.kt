package app.damail.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
enum class ComposeMode {
    @SerialName("new")
    New,

    @SerialName("reply")
    Reply,

    @SerialName("replyAll")
    ReplyAll,

    @SerialName("forward")
    Forward,
}

@Serializable
enum class DraftStatus {
    @SerialName("draft")
    Draft,

    @SerialName("pending")
    Pending,

    @SerialName("queued")
    Queued,

    @SerialName("sending")
    Sending,

    @SerialName("sent")
    Sent,

    @SerialName("failed")
    Failed,

    @SerialName("rejected")
    Rejected,

    Unknown,
}

@Serializable
data class DraftAttachment(
    val path: String,
    val filename: String,
    val contentType: String = "application/octet-stream",
    val size: Long = 0,
)

/** GET/PATCH /api/v1/drafts/:id */
@Serializable
data class Draft(
    val id: Long,
    val accountId: Long,
    val fromAddress: String? = null,
    val mode: ComposeMode = ComposeMode.New,
    val sourceMessageId: Long? = null,
    val threadId: String? = null,
    val to: List<Address> = emptyList(),
    val cc: List<Address> = emptyList(),
    val bcc: List<Address> = emptyList(),
    val subject: String = "",
    val body: String = "",
    val bodyHtml: String? = null,
    /** rich | html */
    val bodyFormat: String = "rich",
    val includeSignature: Boolean = true,
    val includeQuote: Boolean = true,
    val quoteText: String? = null,
    val attachments: List<DraftAttachment> = emptyList(),
    val status: DraftStatus = DraftStatus.Unknown,
    /** web | api | mcp | rule | assistant */
    val source: String = "web",
    val note: String? = null,
    val error: String? = null,
    val sendAt: String? = null,
    val sentAt: String? = null,
    val followUpDays: Int? = null,
    val revision: Int = 0,
    val updatedAt: String = "",
    val sendDelaySec: Int? = null,
)

/** Row of GET /api/v1/drafts */
@Serializable
data class DraftSummary(
    val id: Long,
    val accountId: Long,
    val accountEmail: String = "",
    val fromAddress: String? = null,
    val mode: ComposeMode = ComposeMode.New,
    val sourceMessageId: Long? = null,
    val threadId: String? = null,
    val to: List<Address> = emptyList(),
    val cc: List<Address> = emptyList(),
    val bcc: List<Address> = emptyList(),
    val subject: String = "",
    val status: DraftStatus = DraftStatus.Unknown,
    val source: String = "web",
    val note: String? = null,
    val error: String? = null,
    val sendAt: String? = null,
    val sentAt: String? = null,
    val updatedAt: String = "",
    val snippet: String = "",
    val attachmentCount: Int = 0,
)

/** Body representation of a draft: `rich` is editor output, `html` is the user's own source sent as is. */
enum class BodyFormat(val wire: String) {
    Rich("rich"),
    Html("html"),
    ;

    companion object {
        fun fromWire(value: String?): BodyFormat = entries.firstOrNull { it.wire == value } ?: Rich
    }
}

/** Statuses in which the server still accepts edits (`EDITABLE` in server/src/services/drafts.ts). */
val DraftStatus.editable: Boolean
    get() = this == DraftStatus.Draft || this == DraftStatus.Pending || this == DraftStatus.Failed || this == DraftStatus.Rejected

/**
 * Everything the composer edits. `PATCH /api/v1/drafts/:id` always receives all of it: the server keeps
 * fields that are missing, which could silently keep a change the user did not see (for example a Bcc an
 * agent added later), and an explicit empty list is the only way to clear recipients.
 */
data class DraftFields(
    val accountId: Long,
    /** Sending alias; null means the account's primary address. */
    val fromAddress: String? = null,
    val to: List<Address> = emptyList(),
    val cc: List<Address> = emptyList(),
    val bcc: List<Address> = emptyList(),
    val subject: String = "",
    /** Plain-text alternative of the body. */
    val body: String = "",
    /** Rich or source HTML; null when there is none (the server then builds HTML from [body]). */
    val bodyHtml: String? = null,
    val bodyFormat: BodyFormat = BodyFormat.Rich,
    val includeSignature: Boolean = true,
    val includeQuote: Boolean = true,
    val followUpDays: Int? = null,
) {
    /**
     * Request body for PATCH. Built by hand because three fields must be sent as an explicit JSON `null`
     * (`fromAddress`: primary address, `bodyHtml`: no HTML, `followUpDays`: no reminder) while the shared
     * Json instance omits nulls, which the server reads as "unchanged".
     */
    fun toPatchJson(): JsonObject = buildJsonObject {
        put("accountId", accountId)
        put("fromAddress", fromAddress?.let(::JsonPrimitive) ?: JsonNull)
        put("to", to.toJson())
        put("cc", cc.toJson())
        put("bcc", bcc.toJson())
        put("subject", subject)
        put("body", body)
        put("bodyHtml", bodyHtml?.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull)
        put("bodyFormat", bodyFormat.wire)
        put("includeSignature", includeSignature)
        put("includeQuote", includeQuote)
        put("followUpDays", followUpDays?.let(::JsonPrimitive) ?: JsonNull)
    }

    companion object {
        fun of(draft: Draft): DraftFields = DraftFields(
            accountId = draft.accountId,
            fromAddress = draft.fromAddress,
            to = draft.to,
            cc = draft.cc,
            bcc = draft.bcc,
            subject = draft.subject,
            body = draft.body,
            bodyHtml = draft.bodyHtml,
            bodyFormat = BodyFormat.fromWire(draft.bodyFormat),
            includeSignature = draft.includeSignature,
            includeQuote = draft.includeQuote,
            followUpDays = draft.followUpDays,
        )
    }
}

private fun List<Address>.toJson(): JsonArray = JsonArray(
    mapNotNull { a ->
        val address = a.address?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        buildJsonObject {
            a.name?.trim()?.takeIf { it.isNotEmpty() }?.let { put("name", it) }
            put("address", address)
        }
    },
)

/** POST /api/v1/drafts. Reply, reply-all and forward are filled in by the server from [sourceMessageId]. */
@Serializable
data class DraftCreateRequest(
    val mode: ComposeMode = ComposeMode.New,
    val sourceMessageId: Long? = null,
    /** Required for a new mail when there is more than one mailbox; replies inherit the source's. */
    val accountId: Long? = null,
    /** Initial recipients, any form the server's address parser accepts ("Name <a@b>, c@d"). */
    val to: String? = null,
    val cc: String? = null,
    val bcc: String? = null,
    val subject: String? = null,
    /** Plain text; the server keeps `bodyHtml` empty and the composer shows it as text. */
    val body: String? = null,
)

/** POST /api/v1/drafts/:id/send. [sendAt] is ISO-8601 UTC; [revision] must match what the user reviewed. */
@Serializable
data class SendRequest(val delaySec: Int? = null, val sendAt: String? = null, val revision: Int? = null)

/** POST /api/v1/drafts/:id/reject */
@Serializable
data class RejectRequest(val reason: String? = null)

/** Row of GET /api/admin/accounts, only what the composer needs: the mailbox signature. */
@Serializable
data class AccountSignature(val id: Long, val signatureHtml: String? = null)

package app.damail.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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

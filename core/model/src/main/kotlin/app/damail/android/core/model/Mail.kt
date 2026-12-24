package app.damail.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Mail DTOs mirrored from the DaMail web client (web/src/api.ts). Field names match the JSON.
 * Unknown fields are ignored and unknown enum values fall back to the declared default
 * (see DamailJson), so newer servers do not break older clients.
 */

typealias I18nText = Map<String, String>

@Serializable
data class Address(
    val name: String? = null,
    val address: String? = null,
    /** Contact alias, display only. */
    val alias: String? = null,
)

@Serializable
data class Sender(val name: String? = null, val address: String? = null)

@Serializable
data class SendAlias(val email: String, val name: String? = null)

@Serializable
enum class AccountStatus {
    @SerialName("connecting")
    Connecting,

    @SerialName("syncing")
    Syncing,

    @SerialName("idle")
    Idle,

    @SerialName("error")
    Error,

    @SerialName("disabled")
    Disabled,

    Unknown,
}

/** GET /api/v1/accounts */
@Serializable
data class AccountSummary(
    val id: Long,
    val name: String,
    val email: String,
    val displayName: String? = null,
    val aliases: List<SendAlias> = emptyList(),
    val provider: String = "custom",
    val color: String? = null,
    val enabled: Boolean = true,
    val status: AccountStatus = AccountStatus.Unknown,
    val lastError: String? = null,
    val lastSyncAt: String? = null,
    val inboxUnread: Int = 0,
    val messageCount: Int = 0,
)

/** GET /api/v1/folders */
@Serializable
data class Folder(
    val id: Long,
    val accountId: Long,
    val path: String,
    val name: String,
    /** IMAP special-use flag such as `\Inbox`, `\Sent`, `\Junk`, `\Trash`, `\Archive`, `\Drafts`. */
    val specialUse: String? = null,
    val syncEnabled: Boolean = true,
    val totalCount: Int = 0,
    val unreadCount: Int = 0,
    val localCount: Int = 0,
    val lastSyncAt: String? = null,
)

@Serializable
enum class Priority {
    @SerialName("high")
    High,

    @SerialName("normal")
    Normal,

    @SerialName("low")
    Low,
}

@Serializable
data class InsightBrief(
    val category: String = "",
    val priority: Priority = Priority.Normal,
    val needsReply: Boolean = false,
    val replyDismissed: Boolean = false,
    val hasCode: Boolean = false,
)

@Serializable
data class Amount(val value: Double, val currency: String, val label: String? = null)

@Serializable
data class Extracted(
    val codes: List<String> = emptyList(),
    val amounts: List<Amount> = emptyList(),
    val dueDate: String? = null,
    val trackingNumbers: List<String> = emptyList(),
    val actionItems: List<String> = emptyList(),
)

@Serializable
data class Insight(
    val category: String = "",
    val priority: Priority = Priority.Normal,
    val summary: String = "",
    val needsReply: Boolean = false,
    val replyDismissed: Boolean = false,
    val extracted: Extracted = Extracted(),
    val model: String = "",
    val createdAt: String = "",
)

@Serializable
data class LabelBrief(val id: Long, val name: String, val names: I18nText = emptyMap(), val color: String = "")

@Serializable
data class Label(
    val id: Long,
    val name: String,
    val names: I18nText = emptyMap(),
    val color: String = "",
    val description: String = "",
    val pinned: Boolean = false,
    val source: String = "manual",
    val total: Int = 0,
    val unread: Int = 0,
)

@Serializable
enum class FollowUpStatus {
    @SerialName("open")
    Open,

    @SerialName("due")
    Due,

    @SerialName("replied")
    Replied,

    @SerialName("done")
    Done,
}

@Serializable
data class FollowUpBrief(val id: Long, val status: FollowUpStatus = FollowUpStatus.Open, val dueAt: String? = null)

@Serializable
data class WaitingInfo(
    val messageId: Long,
    val to: Sender = Sender(),
    val sentAt: String,
    val baselineHours: Double? = null,
    val followUp: FollowUpBrief? = null,
)

@Serializable
enum class Risk {
    @SerialName("safe")
    Safe,

    @SerialName("suspicious")
    Suspicious,

    @SerialName("dangerous")
    Dangerous,
}

/** One row of GET /api/v1/threads */
@Serializable
data class ThreadSummary(
    val threadId: String,
    val latestMessageId: Long,
    val subject: String = "",
    val snippet: String = "",
    val from: Sender = Sender(),
    val participants: List<String> = emptyList(),
    val lastDate: String,
    val messageCount: Int = 1,
    val unread: Boolean = false,
    val flagged: Boolean = false,
    val hasAttachments: Boolean = false,
    val hasNeedsReply: Boolean = false,
    val hasReplyDismissed: Boolean = false,
    val accountIds: List<Long> = emptyList(),
    val insight: InsightBrief? = null,
    val risk: Risk? = null,
    val labels: List<LabelBrief> = emptyList(),
    val waiting: WaitingInfo? = null,
    /** Same message received by several mailboxes; actions apply to these too. */
    val copyThreadIds: List<String> = emptyList(),
)

@Serializable
data class ThreadPage(val items: List<ThreadSummary> = emptyList(), val nextCursor: String? = null)

@Serializable
data class AttachmentMeta(
    val index: Int,
    val filename: String? = null,
    val contentType: String = "application/octet-stream",
    val size: Long = 0,
    val cid: String? = null,
    val inline: Boolean = false,
)

@Serializable
data class SecuritySignal(val code: String, val weight: Double = 0.0, val params: Map<String, String> = emptyMap())

@Serializable
data class SecurityLink(
    val href: String,
    val target: String? = null,
    val host: String = "",
    val text: String = "",
    val flags: List<String> = emptyList(),
)

@Serializable
data class SecurityAuth(val spf: String? = null, val dkim: String? = null, val dmarc: String? = null, val domain: String? = null)

@Serializable
data class MessageSecurity(
    val verdict: Risk = Risk.Safe,
    val score: Double = 0.0,
    val signals: List<SecuritySignal> = emptyList(),
    val links: List<SecurityLink> = emptyList(),
    val auth: SecurityAuth? = null,
    val source: String = "rules",
)

@Serializable
data class UnsubscribeState(val status: String, val at: String)

@Serializable
data class UnsubscribeInfo(
    /** one-click | mailto | link */
    val method: String,
    val url: String? = null,
    val fromBody: Boolean = false,
    val unsubscribed: UnsubscribeState? = null,
)

@Serializable
data class Translation(
    val language: String,
    val subject: String,
    val body: String,
    val html: String? = null,
    val model: String = "",
    val createdAt: String = "",
)

@Serializable
data class MessageDetail(
    val id: Long,
    val threadId: String,
    val accountId: Long,
    val accountEmail: String = "",
    val folder: String = "",
    val folderSpecialUse: String? = null,
    val messageId: String? = null,
    val subject: String = "",
    val from: Sender = Sender(),
    val to: List<Address> = emptyList(),
    val cc: List<Address> = emptyList(),
    val replyTo: List<Address> = emptyList(),
    val date: String,
    val seen: Boolean = true,
    val flagged: Boolean = false,
    val answered: Boolean = false,
    val text: String? = null,
    val html: String? = null,
    val attachments: List<AttachmentMeta> = emptyList(),
    val truncated: Boolean = false,
    val size: Long = 0,
    val insight: Insight? = null,
    val labels: List<LabelBrief> = emptyList(),
    val followUp: FollowUpBrief? = null,
    val unsubscribe: UnsubscribeInfo? = null,
    val translation: Translation? = null,
    val security: MessageSecurity? = null,
)

/** GET /api/v1/threads/:id */
@Serializable
data class MailThread(
    val threadId: String,
    val subject: String = "",
    val messages: List<MessageDetail> = emptyList(),
    val copyThreadIds: List<String> = emptyList(),
    val copiesFlagged: Boolean = false,
)

@Serializable
data class CountPair(val total: Int = 0, val unread: Int = 0)

@Serializable
data class AccountStat(
    val id: Long,
    val email: String = "",
    val status: AccountStatus = AccountStatus.Unknown,
    val inboxUnread: Int = 0,
    val messageCount: Int = 0,
    val lastSyncAt: String? = null,
)

/** GET /api/v1/stats — counters for navigation badges and the overview. */
@Serializable
data class MailStats(
    val accounts: List<AccountStat> = emptyList(),
    val inboxUnreadTotal: Int = 0,
    val receivedToday: Int = 0,
    val importantUnread: Int = 0,
    val followUpsDue: Int = 0,
    val unreadTotal: Int = 0,
    val starredTotal: Int = 0,
    val sentTotal: Int = 0,
    val junkTotal: Int = 0,
    val riskyTotal: Int = 0,
    val riskyUnread: Int = 0,
    val allTotal: Int = 0,
    val waitingTotal: Int = 0,
    val draftsTotal: Int = 0,
    val categories: Map<String, CountPair> = emptyMap(),
    val labels: Map<String, CountPair> = emptyMap(),
)

/** Thread list views accepted by GET /api/v1/threads?view= */
@Serializable
enum class MailView(val wire: String) {
    @SerialName("inbox")
    Inbox("inbox"),

    @SerialName("important")
    Important("important"),

    @SerialName("unread")
    Unread("unread"),

    @SerialName("starred")
    Starred("starred"),

    @SerialName("waiting")
    Waiting("waiting"),

    @SerialName("risky")
    Risky("risky"),

    @SerialName("sent")
    Sent("sent"),

    @SerialName("junk")
    Junk("junk"),

    @SerialName("all")
    All("all"),
}

/** Server-sent events from GET /api/v1/events */
sealed interface LiveEvent {
    data object Ready : LiveEvent

    data class NewMessages(val accountId: Long, val folderId: Long, val count: Int) : LiveEvent

    data class MessagesUpdated(val accountId: Long, val folderId: Long) : LiveEvent

    data class AccountStatusChanged(val accountId: Long, val status: AccountStatus, val error: String?) : LiveEvent

    data class DraftsUpdated(val accountId: Long, val draftId: Long, val status: String) : LiveEvent

    data class FollowUpsUpdated(val accountId: Long) : LiveEvent

    companion object {
        /** Account id of the events the app sends itself after a gap in the stream: any mailbox may have changed. */
        const val ANY_ACCOUNT = 0L
    }
}

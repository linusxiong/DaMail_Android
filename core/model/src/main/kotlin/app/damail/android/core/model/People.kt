package app.damail.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Contacts, ignore list and subscriptions (GET /api/admin/contacts, /api/admin/ignored-senders,
 * GET /api/v1/subscriptions) mirrored from the web client (web/src/api.ts).
 */

/** One row of GET /api/admin/contacts: a person or sender, summed from received and sent mail. */
@Serializable
data class ContactRow(
    val address: String,
    val name: String? = null,
    /** The user's own nickname for this address. */
    val alias: String? = null,
    val received: Int = 0,
    val sent: Int = 0,
    val lastDate: String? = null,
    /** On the ignore list (by address or domain): mail is not analyzed. */
    val ignored: Boolean = false,
) {
    /** What to show as the contact's name. */
    val displayName: String get() = alias?.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() } ?: address.substringBefore('@')
}

@Serializable
data class ContactPage(val total: Int = 0, val items: List<ContactRow> = emptyList())

@Serializable
data class IgnoredSender(val pattern: String, val createdAt: String = "")

@Serializable
data class IgnoreBody(val pattern: String)

@Serializable
data class IgnoreResult(val pattern: String = "", val removedInsights: Int = 0)

@Serializable
data class UnignoreResult(val pattern: String = "")

/** Body of PUT /api/admin/contacts/:address/alias; an empty [alias] removes it. */
@Serializable
data class AliasBody(val alias: String)

@Serializable
data class AliasResult(val address: String = "", val alias: String? = null)

/** How a subscription can be left. */
@Serializable
enum class SubscriptionMethod {
    @SerialName("one-click")
    OneClick,

    @SerialName("mailto")
    Mailto,

    @SerialName("link")
    Link,
}

@Serializable
enum class SubscriptionFilter(val wire: String) {
    @SerialName("all")
    All("all"),

    /** Rarely opened: at least 3 mails in the range and an open rate under 20 %. */
    @SerialName("ignored")
    Ignored("ignored"),

    @SerialName("unsubscribed")
    Unsubscribed("unsubscribed"),
}

@Serializable
data class UnsubscribedState(val method: String = "", val status: String = "", val at: String = "") {
    /** Failed attempts do not count as unsubscribed (server rule). */
    val counts: Boolean get() = status != "failed"
}

/** One list/sender in GET /api/v1/subscriptions?page=… */
@Serializable
data class SubscriptionRow(
    val accountId: Long,
    val listKey: String,
    val name: String = "",
    val address: String? = null,
    val count: Int = 0,
    val unread: Int = 0,
    val lastDate: String = "",
    /** The message to POST `/unsubscribe` for. */
    val latestMessageId: Long,
    val threadId: String = "",
    val oneClick: Boolean = false,
    val method: SubscriptionMethod = SubscriptionMethod.Link,
    /** The unsubscribe link was found in the mail body, not in the List-Unsubscribe header. */
    val fromBody: Boolean = false,
    /** Web page to open for [SubscriptionMethod.Link]. */
    val url: String? = null,
    val unsubscribed: UnsubscribedState? = null,
) {
    /** Stable list key: the same list can arrive in several mailboxes. */
    val key: String get() = "$accountId:$listKey"

    val isUnsubscribed: Boolean get() = unsubscribed?.counts == true
}

@Serializable
data class SubscriptionCounts(val all: Int = 0, val ignored: Int = 0, val unsubscribed: Int = 0) {
    operator fun get(filter: SubscriptionFilter): Int = when (filter) {
        SubscriptionFilter.All -> all
        SubscriptionFilter.Ignored -> ignored
        SubscriptionFilter.Unsubscribed -> unsubscribed
    }
}

@Serializable
data class SubscriptionPage(
    val items: List<SubscriptionRow> = emptyList(),
    val total: Int = 0,
    val counts: SubscriptionCounts = SubscriptionCounts(),
)

@Serializable
enum class SubscriptionUnsubscribeStatus {
    /** Unsubscribed (one-click accepted, or the unsubscribe mail was queued). */
    @SerialName("done")
    Done,

    /** The sender did not answer in time; it may still have worked. */
    @SerialName("unconfirmed")
    Unconfirmed,

    /** Only a web page is offered: it has to be opened and finished by the user. */
    @SerialName("opened")
    Opened,
}

/** Response of POST /api/v1/messages/:id/unsubscribe. [message] is localized by the server. */
@Serializable
data class SubscriptionUnsubscribeResult(
    val method: SubscriptionMethod = SubscriptionMethod.Link,
    val status: SubscriptionUnsubscribeStatus = SubscriptionUnsubscribeStatus.Done,
    val message: String = "",
    /** Web page to open (link method). */
    val url: String? = null,
    /** Draft of the unsubscribe mail (mailto method); it can be undone from the outbox before it goes out. */
    val draftId: Long? = null,
)

package app.damail.android.core.model

import kotlinx.serialization.Serializable

/** `GET /api/admin/channels/webpush/vapid`: the server's VAPID public key (base64url, uncompressed P-256). */
@Serializable
data class VapidKey(val publicKey: String)

/**
 * The `config` of a `webpush` channel: a push endpoint and the subscriber's keys (RFC 8291), both base64url.
 * The endpoint is a capability URL: treat it like a password and never log it.
 */
@Serializable
data class WebPushConfig(val endpoint: String, val p256dh: String, val auth: String) {
    // Data classes print their fields; this one holds a capability URL and a secret.
    override fun toString(): String = "WebPushConfig(…)"
}

/** `POST /api/admin/channels` for a `webpush` channel. */
@Serializable
data class WebPushChannelRequest(
    val name: String,
    val config: WebPushConfig,
    val events: List<String>,
    val enabled: Boolean = true,
    val type: String = "webpush",
)

/** `PATCH /api/admin/channels/:id`; a field left null is not sent and stays as it is. */
@Serializable
data class ChannelPatch(
    val config: WebPushConfig? = null,
    val name: String? = null,
    val events: List<String>? = null,
    val enabled: Boolean? = null,
)

/** One entry of `GET /api/admin/channels`: only the id is read, to find out whether a channel still exists. */
@Serializable
data class ChannelRef(val id: Long)

/**
 * `GET /api/admin/channels`: `{items: [...], events, types}`. The app reads `items[].id` (is my channel still there?) and
 * [types], the channel types this server knows: it contains `"webpush"` only on a server with Web Push. This route exists
 * on every version and answers JSON, which makes it the way to detect the feature (a route an old server lacks is
 * answered with its web page, 200 HTML).
 */
@Serializable
data class ChannelList(val items: List<ChannelRef> = emptyList(), val types: List<String> = emptyList())

/** A notification channel as the server returns it (config is masked there). Clients only rely on [id]. */
@Serializable
data class NotifyChannel(
    val id: Long,
    val name: String = "",
    val type: String = "",
    val events: List<String> = emptyList(),
    val enabled: Boolean = true,
)

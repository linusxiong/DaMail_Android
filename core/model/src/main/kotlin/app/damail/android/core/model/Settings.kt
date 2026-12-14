package app.damail.android.core.model

import kotlinx.serialization.Serializable

/** Latest GitHub release as seen by the server (`GET /api/admin/updates`). */
@Serializable
data class LatestRelease(
    val tag: String,
    val name: String = "",
    /** Release page, which carries the release notes. */
    val url: String,
    val publishedAt: String? = null,
    val body: String = "",
)

/**
 * `GET /api/admin/updates[?refresh=1]`. The server caches the GitHub lookup (6 h, errors 30 min).
 * [enabled] is false when the operator turned update checks off (`UPDATE_CHECK=false`).
 */
@Serializable
data class UpdateStatus(
    val enabled: Boolean = false,
    val repo: String = "",
    val latest: LatestRelease? = null,
    val checkedAt: String? = null,
    val error: String? = null,
)

/** `POST /api/admin/accounts/sync`: the request returns once every account has been polled. */
@Serializable
data class SyncAllResult(val ok: Boolean = true, val count: Int = 0)

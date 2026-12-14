package app.damail.android.core.model

import kotlinx.serialization.Serializable

/** GET /api/auth/status */
@Serializable
data class AuthStatus(val needsSetup: Boolean = false, val user: CurrentUser? = null)

@Serializable
data class CurrentUser(val id: Long, val username: String, val locale: String = "zh-CN")

@Serializable
data class LoginRequest(val username: String, val password: String)

/** Generic `{ "ok": true }` style response. */
@Serializable
data class OkResponse(val ok: Boolean = true)

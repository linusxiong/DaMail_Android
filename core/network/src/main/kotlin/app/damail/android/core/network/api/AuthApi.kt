package app.damail.android.core.network.api

import app.damail.android.core.model.AuthStatus
import app.damail.android.core.model.CurrentUser
import app.damail.android.core.model.LoginRequest
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT

/** /api/auth — session sign-in. Server-side logout is intentionally not exposed (ADR 0005). */
interface AuthApi {
    @GET("api/auth/status")
    suspend fun status(): AuthStatus

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): CurrentUser

    @PUT("api/auth/locale")
    suspend fun setLocale(@Body body: LocaleBody): CurrentUser
}

@Serializable
data class LocaleBody(val locale: String)

package app.damail.android.core.network

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** Rewrites requests built against [PLACEHOLDER_BASE_URL] to the current instance. */
internal class BaseUrlInterceptor(private val source: ServerUrlSource) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != "damail.invalid") return chain.proceed(request)
        val base = source.current() ?: throw NoServerException()
        val path = request.url.encodedPath
        val url =
            ServerUrls
                .resolve(base, path)
                .newBuilder()
                .encodedQuery(request.url.encodedQuery)
                .build()
        return chain.proceed(request.newBuilder().url(url).build())
    }
}

/** Thrown when a request is made before an instance URL is known. */
class NoServerException : IOException("No DaMail server configured")

/**
 * DaMail requires `x-damail: 1` on every non-GET session request (CSRF guard) and localizes
 * errors via `x-damail-locale`.
 */
internal class HeadersInterceptor(private val locale: () -> String, private val userAgent: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request =
            chain
                .request()
                .newBuilder()
                .header("x-damail", "1")
                .header("x-damail-locale", locale())
                .header("User-Agent", userAgent)
                .build()
        return chain.proceed(request)
    }
}

/** Broadcasts "the server no longer accepts our session" so the app can return to sign-in. */
class SessionEvents {
    private val expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val sessionExpired: SharedFlow<Unit> = expired.asSharedFlow()

    internal fun notifyExpired() {
        expired.tryEmit(Unit)
    }
}

internal class UnauthorizedInterceptor(private val events: SessionEvents) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val path = chain.request().url.encodedPath
        if (response.code == 401 && !path.endsWith("/api/auth/login") && !path.endsWith("/api/auth/status")) {
            events.notifyExpired()
        }
        return response
    }
}

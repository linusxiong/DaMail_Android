package app.damail.android.core.network

import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass

/**
 * Owns the HTTP stack. One OkHttpClient (shared connection pool) is derived for API calls,
 * long-lived SSE streams and image loading. All of them carry the same cookies and gate handling.
 */
class DamailNetwork(
    serverUrl: ServerUrlSource,
    val cookieJar: SessionCookieJar,
    locale: () -> String,
    userAgent: String,
    val sessionEvents: SessionEvents = SessionEvents(),
    /** The gate (Cloudflare Access, SSO proxy …) in front of the server: service token and "verify again" state. */
    val accessGate: AccessGate = AccessGate(),
    val json: Json = DamailJson,
    debugLogging: Boolean = false,
) {
    /** Base client: cookies, headers, instance URL rewriting. Use for anything that talks to DaMail. */
    val client: OkHttpClient =
        OkHttpClient
            .Builder()
            .cookieJar(cookieJar)
            .addInterceptor(BaseUrlInterceptor(serverUrl))
            .addInterceptor(HeadersInterceptor(locale, userAgent))
            .addInterceptor(UnauthorizedInterceptor(sessionEvents))
            // Per hop: service token headers for the server origin only, and gate answers stop the call (GateInterceptor).
            .addNetworkInterceptor(GateInterceptor(serverUrl, accessGate))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .apply {
                // Debug only: method, path, status or failure. Never bodies or headers (docs/spec/security.md).
                if (debugLogging) {
                    addInterceptor { chain ->
                        val r = chain.request()
                        try {
                            chain.proceed(r).also { android.util.Log.d("DamailHttp", "${r.method} ${r.url.encodedPath} -> ${it.code}") }
                        } catch (e: java.io.IOException) {
                            android.util.Log.w("DamailHttp", "${r.method} ${r.url.encodedPath} failed: $e")
                            throw e
                        }
                    }
                }
            }.build()

    /** Server-sent events: the server pings every 25 s, so a 60 s read timeout doubles as a watchdog. */
    val streamingClient: OkHttpClient =
        client
            .newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()

    private val retrofit: Retrofit =
        Retrofit
            .Builder()
            .baseUrl(PLACEHOLDER_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    private val services = ConcurrentHashMap<KClass<*>, Any>()

    /** Returns the (cached) Retrofit implementation of a service interface from core:network/api. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> service(type: KClass<T>): T = services.getOrPut(type) { retrofit.create(type.java) } as T

    inline fun <reified T : Any> service(): T = service(T::class)

    val events: LiveEventSource by lazy { LiveEventSource(streamingClient, json) }
}

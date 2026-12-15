package app.damail.android.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import java.io.IOException

/** Every failure a repository can surface to the UI. */
sealed class DamailException(message: String?, cause: Throwable? = null) : Exception(message, cause) {
    /** The server answered with an error status. [message] is the server's localized `error` text when present. */
    class Http(val status: Int, message: String?) : DamailException(message)

    /** Session cookie missing, expired or revoked, or wrong credentials on sign-in. [message] is the server text when present. */
    open class Unauthorized(message: String? = null) : DamailException(message)

    /**
     * An access gate in front of the server (Cloudflare Access, Authelia, …) stopped the request; DaMail never saw it.
     * A kind of [Unauthorized] on purpose, so code that already stops or skips on "not authorized" (the background
     * check, the SSE reconnect) does the right thing without knowing about gates; the session is NOT lost.
     * Check for this type first when the difference matters.
     */
    class Gated(val info: GateInfo) : Unauthorized(null)

    /** No connection, DNS, TLS or timeout problems. */
    class Network(cause: Throwable) : DamailException(cause.message, cause)

    /** The response could not be parsed (usually a server/client version mismatch). */
    class Protocol(cause: Throwable) : DamailException(cause.message, cause)
}

@Serializable
private data class ErrorBody(val error: String? = null)

/** Runs a Retrofit call and maps every failure to [DamailException]. */
suspend fun <T> apiCall(block: suspend () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: HttpException) {
    val raw = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
    val text = raw?.let { runCatching { DamailJson.decodeFromString(ErrorBody.serializer(), it).error }.getOrNull() }
    // 401 also carries localized text (e.g. wrong password on sign-in); "unauthorized" is the bare default.
    if (e.code() == 401) throw DamailException.Unauthorized(text?.takeIf { it != "unauthorized" })
    throw DamailException.Http(e.code(), text)
} catch (e: IOException) {
    throw e.toDamailException()
} catch (e: kotlinx.serialization.SerializationException) {
    throw DamailException.Protocol(e)
} catch (e: IllegalArgumentException) {
    throw DamailException.Protocol(e)
}

/** [DamailException.Gated] for a request a gate stopped ([GateSignal]), [DamailException.Network] for any other I/O failure. */
fun IOException.toDamailException(): DamailException =
    if (this is GateSignal) DamailException.Gated(info) else DamailException.Network(this)

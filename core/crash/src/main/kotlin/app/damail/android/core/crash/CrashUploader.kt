package app.damail.android.core.crash

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface UploadResult {
    data class Sent(val eventId: String) : UploadResult

    /** No DSN configured (builds that turned reporting off). */
    data object Disabled : UploadResult

    data class Failed(val code: Int?, val message: String) : UploadResult
}

/** Sends one report. Only called after the user agreed ([CrashReporter]). */
fun interface CrashUploader {
    suspend fun upload(report: CrashReport): UploadResult
}

/**
 * Posts a Sentry envelope to a Sentry-compatible server (GlitchTip). A plain client of its own: no
 * cookies, no credentials of the mail server, no interceptors. The report is redacted once more on
 * the way out.
 */
class EnvelopeUploader(
    private val dsn: Dsn?,
    private val config: CrashConfig,
    private val redactor: Redactor = Redactor.Default,
    base: OkHttpClient? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Debug builds print what the server answered (status and body: an event id, never report content). */
    private val log: ((String) -> Unit)? = null,
) : CrashUploader {
    // Built on first use: the reporter is created on the main thread at start-up, uploads are rare.
    private val client by lazy { (base ?: OkHttpClient()).newBuilder().callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build() }

    override suspend fun upload(report: CrashReport): UploadResult {
        val target = dsn ?: return UploadResult.Disabled
        val body = SentryEnvelope.serialize(report.redacted(redactor), config, target)
        val request = Request.Builder()
            .url(target.envelopeUrl)
            .header("X-Sentry-Auth", SentryEnvelope.authHeader(target, config))
            .header("User-Agent", "damail-android/${config.versionName}")
            .post(body.toRequestBody(SentryEnvelope.CONTENT_TYPE.toMediaType()))
            .build()
        return withContext(io) {
            try {
                client.newCall(request).execute().use { response ->
                    log?.invoke("upload ${report.id}: HTTP ${response.code} ${response.body.string().take(MAX_LOGGED_BODY)}")
                    if (response.isSuccessful) {
                        UploadResult.Sent(report.id)
                    } else {
                        UploadResult.Failed(response.code, response.message.ifEmpty { "HTTP ${response.code}" })
                    }
                }
            } catch (e: IOException) {
                log?.invoke("upload ${report.id} failed: $e")
                UploadResult.Failed(null, e.javaClass.simpleName)
            }
        }
    }

    private companion object {
        const val CALL_TIMEOUT_SECONDS = 20L
        const val MAX_LOGGED_BODY = 200
    }
}

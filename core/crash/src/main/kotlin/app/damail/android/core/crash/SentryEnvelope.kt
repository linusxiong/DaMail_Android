package app.damail.android.core.crash

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

/**
 * A Sentry DSN: `https://<public key>@<host>/<project id>`. The key only allows sending events,
 * which is why it can be committed. Sentry-compatible servers (GlitchTip) take the same thing.
 */
class Dsn private constructor(val publicKey: String, private val base: String, val projectId: String, private val text: String) {
    /** `POST` target of an envelope. */
    val envelopeUrl: String get() = "$base/api/$projectId/envelope/"

    override fun toString() = text

    companion object {
        /** Null for blank or malformed input, which disables uploading. */
        fun parse(value: String?): Dsn? {
            val text = value?.trim().orEmpty()
            val match = Pattern.matchEntire(text) ?: return null
            val (scheme, key, host, project) = match.destructured
            return Dsn(key, "$scheme://$host", project, text)
        }

        private val Pattern = Regex("""(https?)://([A-Za-z0-9]+)(?::[^@/]*)?@([A-Za-z0-9.\-]+(?::\d{1,5})?)/(\d+)""")
    }
}

/**
 * The Sentry envelope protocol, by hand: one `event` item, no SDK (docs/adr, crash reporting).
 *
 * ```
 * {"event_id":"…","sent_at":"…","dsn":"…","sdk":{…}}\n
 * {"type":"event","length":<payload bytes>,"content_type":"application/json"}\n
 * <event JSON>\n
 * ```
 * The event follows https://develop.sentry.dev/sdk/data-model/event-payloads/: exception values go
 * oldest cause first and frames oldest call first, the reverse of what Java prints.
 */
object SentryEnvelope {
    const val CONTENT_TYPE = "application/x-sentry-envelope"
    const val SDK_NAME = "damail.crash"
    private const val MAX_EXTRA_TRACE = 32_000

    private val Compact = Json { encodeDefaults = true }

    /** The `X-Sentry-Auth` header value. */
    fun authHeader(dsn: Dsn, config: CrashConfig) =
        "Sentry sentry_version=7, sentry_key=${dsn.publicKey}, sentry_client=damail-android/${config.versionName}"

    fun serialize(report: CrashReport, config: CrashConfig, dsn: Dsn, sentAt: Instant = Instant.now()): ByteArray {
        val payload = Compact.encodeToString(JsonObject.serializer(), event(report, config)).toByteArray(Charsets.UTF_8)
        val header = buildJsonObject {
            put("event_id", report.id)
            put("sent_at", sentAt.toString())
            put("dsn", dsn.toString())
            putJsonObject("sdk") {
                put("name", SDK_NAME)
                put("version", config.versionName)
            }
        }
        val item = buildJsonObject {
            put("type", "event")
            put("length", payload.size)
            put("content_type", "application/json")
        }
        return (line(header) + line(item)).toByteArray(Charsets.UTF_8) + payload + '\n'.code.toByte()
    }

    private fun line(o: JsonObject) = Compact.encodeToString(JsonObject.serializer(), o) + "\n"

    fun event(report: CrashReport, config: CrashConfig): JsonObject = buildJsonObject {
        put("event_id", report.id)
        put("timestamp", Instant.ofEpochMilli(report.timeMillis).toString())
        put("platform", "java")
        put("level", if (report.kind == CrashKind.Anr) "error" else "fatal")
        put("release", config.release)
        put("dist", config.versionCode.toString())
        put("environment", config.buildType)
        putJsonObject("sdk") {
            put("name", SDK_NAME)
            put("version", config.versionName)
        }
        put("exception", exception(report, config))
        putJsonObject("contexts") {
            putJsonObject("os") {
                put("name", "Android")
                put("version", report.device.release)
            }
            putJsonObject("device") {
                // `name` is required by the schema and normally a host name: the model is all we share.
                put("name", report.device.model)
                put("manufacturer", report.device.manufacturer)
                put("model", report.device.model)
                put("arch", report.device.abi)
            }
            putJsonObject("app") {
                put("app_identifier", config.appId)
                put("app_version", report.app.versionName)
                put("app_build", report.app.versionCode.toString())
                put("build_type", report.app.buildType)
            }
        }
        putJsonObject("tags") {
            put("kind", report.kind.name.lowercase())
            put("build_type", report.app.buildType)
            put("android_sdk", report.device.sdk.toString())
            put("locale", report.locale.ifEmpty { "unknown" })
            report.thread?.let { put("thread", it.take(MAX_TAG)) }
        }
        val extra = buildJsonObject {
            report.exit?.let { put("exit", it) }
            report.trace?.let { put("trace", it.take(MAX_EXTRA_TRACE)) }
        }
        if (extra.isNotEmpty()) put("extra", extra)
    }

    private fun exception(report: CrashReport, config: CrashConfig): JsonObject = buildJsonObject {
        putJsonArray("values") {
            // Oldest cause first, the exception that was thrown last.
            report.exceptions.asReversed().forEachIndexed { index, e ->
                val outermost = index == report.exceptions.size - 1
                add(
                    buildJsonObject {
                        put("type", e.type.substringAfterLast('.'))
                        e.type.substringBeforeLast('.', "").takeIf { it.isNotEmpty() }?.let { put("module", it) }
                        if (!e.message.isNullOrEmpty()) put("value", e.message)
                        putJsonObject("mechanism") {
                            put("type", mechanism(report.kind))
                            put("handled", false)
                            if (!outermost) put("source", "cause")
                        }
                        if (e.frames.isNotEmpty()) {
                            putJsonObject("stacktrace") { put("frames", frames(e.frames, config)) }
                        }
                    },
                )
            }
        }
    }

    private fun mechanism(kind: CrashKind) = when (kind) {
        CrashKind.Jvm -> "UncaughtExceptionHandler"
        CrashKind.Native -> "signal"
        CrashKind.Anr -> "anr"
    }

    /** Oldest call first: the crash site is the last frame. */
    private fun frames(frames: List<StackFrame>, config: CrashConfig): JsonArray = buildJsonArray {
        frames.asReversed().forEach { f ->
            add(
                buildJsonObject {
                    f.function?.let { put("function", it) }
                    f.module?.let { put("module", it) }
                    f.file?.let { put("filename", it) }
                    if (f.line > 0) put("lineno", f.line)
                    put("in_app", f.module?.startsWith(config.appId) == true)
                    if (f.native) put("platform", "native")
                },
            )
        }
    }

    private const val MAX_TAG = 190
}

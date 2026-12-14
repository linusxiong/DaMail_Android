package app.damail.android.core.data.drafts

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody
import okio.BufferedSink
import okio.Buffer
import okio.Source

/**
 * A file to attach, read lazily so large files are streamed to the server instead of being held in
 * memory. The Android side wraps a `content://` URI (feature:compose); tests use in-memory bytes.
 */
interface UploadSource {
    val name: String
    val mimeType: String

    /** Size in bytes, or -1 when unknown (the upload is then sent chunked). */
    val size: Long

    /** Opens a fresh stream; called again if OkHttp has to resend the body after a dropped connection. */
    fun open(): Source
}

/** Streams an [UploadSource] and reports bytes written so far as OkHttp sends them. */
internal class StreamingBody(
    private val source: UploadSource,
    private val onProgress: (sent: Long, total: Long) -> Unit,
) : RequestBody() {
    override fun contentType() = source.mimeType.toMediaTypeOrNull() ?: DEFAULT_TYPE

    override fun contentLength(): Long = source.size

    // The stream can be reopened, so a retried request is fine.
    override fun isOneShot(): Boolean = false

    override fun writeTo(sink: BufferedSink) {
        source.open().use { input ->
            val buffer = Buffer()
            var sent = 0L
            while (true) {
                val read = input.read(buffer, CHUNK)
                if (read == -1L) break
                sink.write(buffer, read)
                sent += read
                onProgress(sent, source.size)
            }
        }
    }

    private companion object {
        const val CHUNK = 16L * 1024
        val DEFAULT_TYPE = "application/octet-stream".toMediaType()
    }
}

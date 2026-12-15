package app.damail.android.feature.reader.data

import app.damail.android.core.data.AppGraph
import app.damail.android.core.network.DamailException
import app.damail.android.core.network.toDamailException
import app.damail.android.feature.reader.share.MediaStoreSaver
import app.damail.android.feature.reader.share.ShareFiles
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException

/** Saves a downloaded file where the user can find it (Downloads). Returns false when it could not. */
fun interface FileSaver {
    suspend fun save(file: File, displayName: String, mimeType: String): Boolean
}

/** Downloads of attachments and message sources; a fake stands in for it in ViewModel tests. */
interface AttachmentRepository {
    /** Downloads one attachment into the shareable cache directory. [filename] is sender-supplied and gets sanitized. */
    suspend fun download(messageId: Long, index: Int, filename: String?): File

    /** The original `.eml`. */
    suspend fun downloadSource(messageId: Long): File

    /** Copies a downloaded file into the user's Downloads. [declaredType] is the type the mail declared for it. */
    suspend fun saveToDownloads(file: File, declaredType: String): Boolean

    /** Deletes downloads older than [maxAgeMillis]. */
    suspend fun trim(maxAgeMillis: Long = AttachmentFiles.DAY_MILLIS)
}

/**
 * Downloads attachments and message sources through the authenticated client into
 * `cache/attachments/<message>-<n>/`, the only directory the reader's FileProvider exposes. Files are
 * temporary: [trim] drops old ones whenever a new download starts.
 */
class AttachmentFiles(
    private val client: OkHttpClient,
    /** The app's cache directory; resolved on first use because the lookup touches the disk. */
    cacheRoot: () -> File,
    /** Absolute URL for a server path. In the app this is the placeholder host the base-URL interceptor rewrites. */
    private val urlFor: (path: String) -> HttpUrl,
    private val saver: FileSaver,
    /** Resolves a MIME type from a file name and the type the mail declared (Android's MimeTypeMap in the app). */
    private val mimeType: (filename: String, declared: String) -> String = { _, declared -> declared },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) : AttachmentRepository {
    private val root by lazy { File(cacheRoot(), DIR) }

    override suspend fun download(messageId: Long, index: Int, filename: String?): File =
        fetch("/api/v1/messages/$messageId/attachments/$index", "$messageId-$index", safeName(filename, "attachment-${index + 1}"))

    override suspend fun downloadSource(messageId: Long): File =
        fetch("/api/v1/messages/$messageId/raw", "$messageId-source", "message-$messageId.eml")

    override suspend fun saveToDownloads(file: File, declaredType: String): Boolean =
        saver.save(file, file.name, mimeType(file.name, declaredType))

    override suspend fun trim(maxAgeMillis: Long) {
        runInterruptible(io) {
            val limit = clock() - maxAgeMillis
            root.listFiles()?.forEach { if (it.lastModified() < limit) it.deleteRecursively() }
        }
    }

    private suspend fun fetch(path: String, folderName: String, fileName: String): File = runInterruptible(io) {
        val target = File(File(root, folderName), fileName)
        check(target.canonicalPath.startsWith(root.canonicalPath + File.separator)) { "path escapes the attachment directory" }
        if (target.isFile && target.length() > 0) {
            target.setLastModified(clock())
            return@runInterruptible target
        }
        target.parentFile?.mkdirs()
        val partial = File(target.parentFile, "$fileName.part")
        try {
            client.newCall(Request.Builder().url(urlFor(path)).build()).execute().use { response ->
                when {
                    response.code == UNAUTHORIZED -> throw DamailException.Unauthorized()
                    !response.isSuccessful -> throw DamailException.Http(response.code, null)
                }
                partial.sink().buffer().use { it.writeAll(response.body.source()) }
            }
            if (!partial.renameTo(target)) throw IOException("cannot move download into place")
            target
        } catch (e: IOException) {
            partial.delete()
            // An access gate (e.g. an expired Cloudflare Access cookie) is not a network failure.
            throw e.toDamailException()
        } catch (e: DamailException) {
            partial.delete()
            throw e
        }
    }

    companion object {
        const val DIR = "attachments"
        const val DAY_MILLIS = 24 * 60 * 60 * 1000L
        private const val UNAUTHORIZED = 401
        private const val MAX_NAME = 100

        /**
         * A file name that is safe on this file system: no path separators or control characters,
         * no leading dots, bounded length with the extension kept.
         */
        fun safeName(name: String?, fallback: String): String {
            val cleaned =
                (name ?: "")
                    .map { if (it.isISOControl() || it in "/\\:*?\"<>|") '_' else it }
                    .joinToString("")
                    .trim()
                    .trimStart('.')
                    .trimEnd('.', ' ')
            if (cleaned.isBlank()) return fallback
            if (cleaned.length <= MAX_NAME) return cleaned
            val ext = cleaned.substringAfterLast('.', "").takeIf { it.length in 1..10 }?.let { ".$it" }.orEmpty()
            return cleaned.take(MAX_NAME - ext.length) + ext
        }
    }
}

fun AppGraph.attachmentRepository(): AttachmentRepository = singleton<AttachmentRepository> {
    val base = "http://${app.damail.android.feature.reader.html.HtmlPreparer.INLINE_HOST}"
    AttachmentFiles(
        client = it.network.client,
        cacheRoot = { it.context.cacheDir },
        urlFor = { path -> (base + path).toHttpUrl() },
        saver = MediaStoreSaver(it.context),
        mimeType = ShareFiles::mimeType,
    )
}

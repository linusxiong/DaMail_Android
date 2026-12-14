package app.damail.android.feature.reader.share

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import app.damail.android.feature.reader.data.FileSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hands downloaded files to other apps. Only `content://` URIs from the reader's own FileProvider
 * leave the app, with a read grant for that single intent and an explicit chooser (docs/spec/security.md).
 */
object ShareFiles {
    private fun authority(context: Context) = "${context.packageName}.reader.fileprovider"

    /** MIME type from the file extension (the server serves attachments as octet-stream), else the declared type. */
    fun mimeType(filename: String, declared: String?): String {
        val fromExtension = MimeTypeMap.getSingleton().getMimeTypeFromExtension(filename.substringAfterLast('.', "").lowercase())
        return fromExtension ?: declared?.takeIf { it.isNotBlank() && it != "application/octet-stream" } ?: "application/octet-stream"
    }

    /** The provider resolves canonical paths (disk access), so the URI is built off the main thread. */
    private suspend fun uriFor(context: Context, file: File): Uri =
        withContext(Dispatchers.IO) { FileProvider.getUriForFile(context, authority(context), file) }

    /** Opens [file] in another app. Returns false when nothing can display it. */
    suspend fun open(context: Context, file: File, mimeType: String, chooserTitle: String): Boolean {
        val uri = uriFor(context, file)
        val view =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        view.clipData = ClipData.newRawUri(file.name, uri)
        return launch(context, Intent.createChooser(view, chooserTitle))
    }

    suspend fun share(context: Context, file: File, mimeType: String, chooserTitle: String): Boolean {
        val uri = uriFor(context, file)
        val send =
            Intent(Intent.ACTION_SEND)
                .setType(mimeType)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(file.name, uri)
        return launch(context, Intent.createChooser(send, chooserTitle))
    }

    private fun launch(context: Context, chooser: Intent): Boolean {
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(chooser) }.isSuccess
    }
}

/** Copies a file into the shared Downloads collection with MediaStore, which needs no storage permission (API 29+). */
class MediaStoreSaver(private val context: Context) : FileSaver {
    override suspend fun save(file: File, displayName: String, mimeType: String): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: error("no output stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }
}

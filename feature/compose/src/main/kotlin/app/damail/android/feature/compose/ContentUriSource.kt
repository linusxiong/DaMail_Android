package app.damail.android.feature.compose

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import app.damail.android.core.data.drafts.UploadSource
import okio.Source
import okio.source
import java.io.IOException

/**
 * A file chosen with the system picker. Nothing is read until the upload starts, and then it is streamed:
 * no storage permission is needed because the picker grants access to exactly the chosen URIs.
 */
internal class ContentUriSource private constructor(
    private val resolver: ContentResolver,
    private val uri: Uri,
    override val name: String,
    override val mimeType: String,
    override val size: Long,
) : UploadSource {
    override fun open(): Source = (resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")).source()

    companion object {
        /** Reads name, size and type of [uri]. Queries the provider: call off the main thread. */
        fun resolve(resolver: ContentResolver, uri: Uri): ContentUriSource {
            var name: String? = null
            var size = -1L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameColumn >= 0 && !cursor.isNull(nameColumn)) name = cursor.getString(nameColumn)
                    val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn)
                }
            }
            val type = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            return ContentUriSource(resolver, uri, name ?: uri.lastPathSegment ?: "attachment", type, size)
        }
    }
}

package app.damail.android.feature.settings.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import app.damail.android.feature.settings.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import app.damail.android.core.ui.R as UiR

/** Copy and share for a report's (already redacted) text. */
internal object ReportActions {
    private const val DIRECTORY = "crash-reports"
    private fun authority(context: Context) = "${context.packageName}.diagnostics.fileprovider"

    /** To the clipboard. Android 13+ confirms by itself; older versions get a toast. */
    fun copy(context: Context, text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("DaMail", text))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, UiR.string.common_copied, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Shares [text] as a `.txt` through the share sheet. The file is the only one in `cache/crash-reports/`
     * (older ones are removed), reachable by URI for this one intent.
     */
    suspend fun share(context: Context, text: String, name: String): Boolean {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
            dir.listFiles().orEmpty().forEach { it.delete() }
            val file = File(dir, name).apply { writeText(text) }
            FileProvider.getUriForFile(context, authority(context), file)
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.settings_diag_share_subject))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(name, uri)
        val chooser = Intent.createChooser(
            send,
            context.getString(R.string.settings_diag_share_title),
        ).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(chooser) }.isSuccess
    }

    /** A file name the receiving app shows: `damail-crash-<time>.txt`. */
    fun fileName(timeMillis: Long): String = "damail-crash-$timeMillis.txt"
}

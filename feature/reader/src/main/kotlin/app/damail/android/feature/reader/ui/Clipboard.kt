package app.damail.android.feature.reader.ui

import android.content.ClipData
import android.content.ClipDescription
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch

/**
 * Returns a function that copies text. [sensitive] hides the clip preview (verification codes);
 * [onCopied] runs afterwards, and is skipped on Android 13+, which confirms copying itself.
 */
@Composable
internal fun rememberCopier(onCopied: () -> Unit): (text: String, sensitive: Boolean) -> Unit {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val done = androidx.compose.runtime.rememberUpdatedState(onCopied)
    return remember(clipboard, scope) {
        { text, sensitive ->
            scope.launch {
                val clip = ClipData.newPlainText(null, text)
                if (sensitive) {
                    clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
                }
                clipboard.setClipEntry(ClipEntry(clip))
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) done.value()
            }
        }
    }
}

private val EXTRA_IS_SENSITIVE: String = if (Build.VERSION.SDK_INT >=
    Build.VERSION_CODES.TIRAMISU
) {
    ClipDescription.EXTRA_IS_SENSITIVE
} else {
    "android.content.extra.IS_SENSITIVE"
}

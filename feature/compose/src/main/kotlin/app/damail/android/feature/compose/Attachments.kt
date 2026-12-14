package app.damail.android.feature.compose

import android.text.format.Formatter
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.DraftAttachment
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AttachmentRow(attachment: DraftAttachment, editable: Boolean, onRemove: () -> Unit) {
    val context = LocalContext.current
    BasicComponent(
        title = attachment.filename,
        summary = Formatter.formatShortFileSize(context, attachment.size),
        startAction = {
            Icon(DamailIcons.Attach, null, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(end = 12.dp))
        },
        endActions = {
            if (editable) IconButton(onClick = onRemove) { Icon(DamailIcons.Close, stringResource(R.string.compose_remove)) }
        },
    )
}

/** A file on its way to the server: progress while it uploads, the server's reason (too large, ...) when it failed. */
@Composable
internal fun UploadRow(item: UploadItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val size = if (item.size >= 0) Formatter.formatShortFileSize(context, item.size) else ""
    BasicComponent(
        title = item.name,
        summary = item.error?.userMessage() ?: size,
        summaryColor = if (item.error != null) {
            BasicComponentDefaults.summaryColor(color = MiuixTheme.colorScheme.error)
        } else {
            BasicComponentDefaults.summaryColor()
        },
        startAction = {
            Icon(DamailIcons.Attach, null, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(end = 12.dp))
        },
        endActions = {
            if (item.error != null) IconButton(onClick = onDismiss) { Icon(DamailIcons.Close, stringResource(R.string.compose_remove)) }
        },
        bottomAction = if (item.error == null) {
            {
                LinearProgressIndicator(
                    progress = item.fraction.takeIf {
                        item.size > 0
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        } else {
            null
        },
    )
}

package app.damail.android.feature.compose

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.DraftAttachment
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The mail's files as small cards under the body, uploads that are still running last. */
@Composable
internal fun Attachments(ready: ComposeUiState.Ready, vm: ComposeViewModel) {
    if (ready.attachments.isEmpty() && ready.uploads.isEmpty()) return
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ready.attachments.forEach { file ->
            FileCard(
                name = file.filename,
                detail = Formatter.formatShortFileSize(context, file.size),
                icon = iconOf(file),
                onRemove = if (ready.editable) ({ vm.removeAttachment(file.path) }) else null,
            )
        }
        ready.uploads.forEach { item ->
            // The server's reason (too large, ...) replaces the size when an upload failed.
            FileCard(
                name = item.name,
                detail = item.error?.userMessage() ?: if (item.size >= 0) Formatter.formatShortFileSize(context, item.size) else "",
                detailColor = if (item.error != null) MiuixTheme.colorScheme.error else Color.Unspecified,
                icon = DamailIcons.Attach,
                progress = if (item.error == null) item.fraction else null,
                sized = item.size > 0,
                onRemove = if (item.error != null) ({ vm.dismissUpload(item.id) }) else null,
            )
        }
    }
}

@Composable
private fun iconOf(file: DraftAttachment): ImageVector =
    if (file.contentType.startsWith("image/")) DamailIcons.Image else DamailIcons.Report

@Composable
private fun FileCard(
    name: String,
    detail: String,
    icon: ImageVector,
    detailColor: Color = Color.Unspecified,
    /** Null: not uploading. */
    progress: Float? = null,
    sized: Boolean = true,
    onRemove: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerHigh)) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, null, Modifier.size(26.dp), tint = colors.primary)
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(name, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (detail.isNotEmpty()) {
                    Text(
                        detail,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        color = detailColor.takeOrElse { colors.onSurfaceVariantSummary },
                    )
                }
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove, minWidth = 48.dp, minHeight = 48.dp) {
                    Icon(
                        DamailIcons.Close,
                        stringResource(R.string.compose_remove),
                        Modifier.size(20.dp),
                        tint = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }
        if (progress != null) {
            LinearProgressIndicator(
                progress = progress.takeIf { sized },
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            )
        }
    }
}

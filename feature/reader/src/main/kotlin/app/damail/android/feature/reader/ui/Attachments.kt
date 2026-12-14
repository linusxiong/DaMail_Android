package app.damail.android.feature.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.AttachmentMeta
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** What the list can do with an attachment. */
internal class AttachmentActions(
    val open: (AttachmentMeta) -> Unit,
    val share: (AttachmentMeta) -> Unit,
    val save: (AttachmentMeta) -> Unit,
)

/**
 * Files of a message: tap to open, with share and save beside it. Inline images shown in the body
 * are not listed (the caller filters them).
 */
@Composable
internal fun AttachmentList(
    messageId: Long,
    files: List<AttachmentMeta>,
    downloading: Set<String>,
    actions: AttachmentActions,
    modifier: Modifier = Modifier,
) {
    Card(modifier) {
        Column {
            files.forEach { file ->
                val busy = "$messageId:${file.index}" in downloading
                Row(
                    Modifier
                        .clickable(enabled = !busy) { actions.open(file) }
                        .defaultMinSize(minHeight = 56.dp)
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        iconFor(file),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(24.dp),
                    )
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(
                            file.filename ?: stringResource(R.string.reader_attachment_n, file.index + 1),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(formatSize(file.size), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (busy) {
                        InfiniteProgressIndicator(Modifier.padding(end = 12.dp), color = MiuixTheme.colorScheme.primary, size = 20.dp)
                    } else {
                        IconButton(onClick = { actions.share(file) }) {
                            Icon(
                                DamailIcons.Share,
                                contentDescription = stringResource(R.string.reader_share),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(onClick = { actions.save(file) }) {
                            Icon(
                                DamailIcons.Download,
                                contentDescription = stringResource(R.string.reader_save),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun iconFor(file: AttachmentMeta): ImageVector = when {
    file.contentType.startsWith("image/") -> DamailIcons.Image
    file.contentType == "application/pdf" || file.contentType.startsWith("text/") -> DamailIcons.Report
    else -> DamailIcons.Attach
}

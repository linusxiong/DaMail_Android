package app.damail.android.feature.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.AttachmentMeta
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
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
 * Files of a message, across the page with a hairline under each: tap to open, with share and save beside it. Inline
 * images shown in the body are not listed (the caller filters them).
 */
@Composable
internal fun AttachmentList(
    messageId: Long,
    files: List<AttachmentMeta>,
    downloading: Set<String>,
    actions: AttachmentActions,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider(Modifier.padding(start = PageMargin), thickness = 0.5.dp)
        files.forEach { file ->
            val busy = "$messageId:${file.index}" in downloading
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy, role = Role.Button) { actions.open(file) }
                    .rowDivider(start = PageMargin + FileIcon + 14.dp, end = 0.dp)
                    .heightIn(min = 60.dp)
                    .padding(start = PageMargin, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(iconFor(file), contentDescription = null, tint = colors.primary, modifier = Modifier.size(FileIcon))
                Column(Modifier.weight(1f).padding(start = 14.dp, top = 8.dp, bottom = 8.dp)) {
                    Text(
                        file.filename ?: stringResource(R.string.reader_attachment_n, file.index + 1),
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        maxLines = 1,
                        // The type at the end matters more than the middle of a long name.
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    Text(formatSize(file.size), fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurfaceVariantSummary)
                }
                if (busy) {
                    InfiniteProgressIndicator(Modifier.padding(end = 14.dp), color = colors.primary, size = 20.dp)
                } else {
                    FileButton(DamailIcons.Share, stringResource(R.string.reader_share)) { actions.share(file) }
                    FileButton(DamailIcons.Download, stringResource(R.string.reader_save)) { actions.save(file) }
                }
            }
        }
    }
}

private val FileIcon = 28.dp

@Composable
private fun FileButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun iconFor(file: AttachmentMeta): ImageVector = when {
    file.contentType.startsWith("image/") -> DamailIcons.Image
    file.contentType == "application/pdf" || file.contentType.startsWith("text/") -> DamailIcons.Report
    else -> DamailIcons.Attach
}

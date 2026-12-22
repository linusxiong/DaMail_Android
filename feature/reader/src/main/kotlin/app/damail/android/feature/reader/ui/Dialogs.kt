package app.damail.android.feature.reader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.feature.reader.R
import app.damail.android.feature.reader.security.LinkRisk
import app.damail.android.feature.reader.security.LinkWarning
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** Cancel + confirm dialog; [danger] colors the confirm button as a destructive action. */
@Composable
internal fun ConfirmDialog(
    show: Boolean,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    summary: String? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) = AppAlert(
    show = show,
    title = title,
    message = summary,
    confirmText = confirmText,
    onConfirm = {
        onDismiss()
        onConfirm()
    },
    onDismissRequest = onDismiss,
    destructive = danger,
    content = content,
)

/** Shown before opening a link the server flagged, or any link in a dangerous mail: the real target comes first. */
@Composable
internal fun RiskyLinkDialog(show: Boolean, warning: LinkWarning, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val reasons = LocalResources.current.linkReasons(warning)
    ConfirmDialog(
        show = show,
        title = stringResource(R.string.reader_link_title),
        confirmText = stringResource(R.string.reader_link_open),
        danger = true,
        onConfirm = onOpen,
        onDismiss = onDismiss,
    ) {
        // Such addresses can be endless; the buttons stay on the screen.
        Column(
            Modifier.padding(top = 12.dp).heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UrlBlock(stringResource(R.string.reader_link_url), warning.href)
            warning.target?.let { UrlBlock(stringResource(R.string.reader_link_target), it) }
            if (reasons.isNotEmpty()) {
                Text(stringResource(R.string.reader_link_reasons), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                reasons.forEach { Reason(it, fontSize = 14.sp) }
            }
        }
    }
}

/** A URL in monospace with its registrable domain emphasized, so look-alike hosts stand out. */
@Composable
private fun UrlBlock(label: String, url: String) {
    val parts = LinkRisk.split(url)
    val error = MiuixTheme.colorScheme.error
    Text(label, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    Text(
        buildAnnotatedString {
            append(parts.before)
            append(parts.sub)
            withStyle(SpanStyle(color = error, fontWeight = FontWeight.Bold)) { append(parts.main) }
            append(parts.after)
        },
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
    )
}

@Composable
internal fun RemoteImagesDialog(show: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        show = show,
        title = stringResource(R.string.reader_images_title),
        summary = stringResource(R.string.reader_images_dangerous),
        confirmText = stringResource(R.string.reader_images_confirm),
        danger = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

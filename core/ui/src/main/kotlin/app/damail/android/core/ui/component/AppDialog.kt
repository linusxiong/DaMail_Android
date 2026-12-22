package app.damail.android.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Dialog with its own content (a form, a choice, a confirmation with details). For a plain question use [AppAlert].
 *
 * Every dialog goes through this wrapper: miuix paints dialogs in the page color, which is black in the dark theme, so on
 * a dimmed black page the dialog would have no edge at all.
 */
@Composable
fun AppDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    summary: String? = null,
    content: @Composable () -> Unit,
) {
    OverlayDialog(
        show = show,
        modifier = modifier,
        title = title,
        summary = summary,
        backgroundColor = MiuixTheme.colorScheme.surfaceContainer,
        cornerRadius = 34.dp,
        onDismissRequest = onDismissRequest,
        content = content,
    )
}

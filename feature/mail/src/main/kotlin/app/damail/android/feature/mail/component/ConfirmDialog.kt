package app.damail.android.feature.mail.component

import androidx.compose.runtime.Composable
import app.damail.android.core.ui.component.AppAlert

/** Cancel / confirm dialog for destructive or bulk actions. */
@Composable
internal fun ConfirmDialog(
    show: Boolean,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) = AppAlert(
    show = show,
    title = title,
    confirmText = confirmText,
    onConfirm = {
        onDismiss()
        onConfirm()
    },
    onDismissRequest = onDismiss,
    destructive = destructive,
)

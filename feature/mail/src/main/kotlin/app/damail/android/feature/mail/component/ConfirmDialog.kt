package app.damail.android.feature.mail.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.list.Question
import app.damail.android.feature.mail.list.RowChanges

private data class Words(val title: String, val confirm: String, val message: String?)

/**
 * Cancel / confirm dialog for destructive or bulk actions. While it closes it keeps the words it was asked with, whatever
 * is passed by then: what they count (the selection, the unread mail) is gone with the answer.
 */
@Composable
internal fun ConfirmDialog(
    show: Boolean,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    message: String? = null,
) {
    val current = Words(title, confirmText, message)
    var words by remember { mutableStateOf(current) }
    if (show) words = current
    AppAlert(
        show = show,
        title = words.title,
        message = words.message,
        confirmText = words.confirm,
        onConfirm = {
            // Its buttons can still be tapped while it closes.
            if (show) {
                onConfirm()
                onDismiss()
            }
        },
        onDismissRequest = onDismiss,
        destructive = destructive,
    )
}

/** The question in front of what is waiting in [changes]. One per page with a list of conversations. */
@Composable
internal fun ConfirmChange(changes: RowChanges) {
    val pending by changes.pending.collectAsStateWithLifecycle()
    val question = pending?.question
    ConfirmDialog(
        show = question != null,
        title = question?.title(pending?.rows.orEmpty().size).orEmpty(),
        confirmText = question?.let { stringResource(it.confirmRes()) }.orEmpty(),
        message = if (question == Question.DeleteForever) stringResource(R.string.mail_confirm_no_way_back) else null,
        destructive = true,
        onConfirm = changes::confirm,
        onDismiss = changes::dismiss,
    )
}

/** [count]: rows of the list, so a conversation is one, and so are the copies of a mail in several mailboxes. */
@Composable
private fun Question.title(count: Int): String {
    val (one, many) = when (this) {
        Question.Delete -> R.string.mail_confirm_delete to R.plurals.mail_confirm_delete_n
        Question.DeleteForever -> R.string.mail_confirm_delete_forever to R.plurals.mail_confirm_delete_forever_n
        Question.Junk -> R.string.mail_confirm_junk to R.plurals.mail_confirm_junk_n
    }
    return if (count == 1) stringResource(one) else pluralStringResource(many, count, count)
}

private fun Question.confirmRes(): Int = when (this) {
    Question.Delete -> R.string.mail_action_trash
    Question.DeleteForever -> R.string.mail_action_delete_forever
    Question.Junk -> R.string.mail_action_junk
}

package app.damail.android.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.damail.android.core.model.Folder
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.rememberLast
import app.damail.android.feature.reader.security.LinkRisk
import app.damail.android.feature.reader.security.LinkWarning
import app.damail.android.feature.reader.ui.ConfirmDialog
import app.damail.android.feature.reader.ui.OverlayState
import app.damail.android.feature.reader.ui.RemoteImagesDialog
import app.damail.android.feature.reader.ui.RiskyLinkDialog
import app.damail.android.feature.reader.ui.senderName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the conversation asks before it does it. Holds ids, not mail: a question is still there after a rotation. */
@Serializable
internal sealed interface Question {
    @Serializable
    data class Remove(val removal: Removal) : Question

    @Serializable
    data class Unsubscribe(val messageId: Long) : Question

    @Serializable
    data class RiskyLink(val warning: LinkWarning) : Question

    @Serializable
    data class RemoteImages(val messageId: Long) : Question
}

/** Keeps a question that is open; one on its way out is answered. */
internal val QuestionSaver =
    Saver<OverlayState<Question>, String>(
        save = { state -> state.value?.takeIf { state.visible }?.let { Json.encodeToString(Question.serializer(), it) } },
        restore = { saved ->
            try {
                OverlayState<Question>().apply { show(Json.decodeFromString(Question.serializer(), saved)) }
            } catch (_: SerializationException) {
                // Written by another version of the app.
                null
            }
        },
    )

/** Asks before [kind] is done to a message, or to the whole conversation ([messageId] null). Nothing to do: nothing to ask. */
internal fun OverlayState<Question>.remove(vm: ThreadViewModel, kind: Removal.Kind, messageId: Long?, folder: Folder? = null) {
    vm.removal(kind, messageId, folder)?.let { show(Question.Remove(it)) }
}

/** Renders [question]. It closes before it acts. */
@Composable
internal fun ThreadQuestions(question: OverlayState<Question>, state: ThreadUiState, vm: ThreadViewModel, open: (String) -> Unit) {
    val current = question.value ?: return
    val show = question.visible
    val dismiss = question::dismiss
    key(question.generation) {
        when (current) {
            is Question.Remove -> RemoveDialog(show, current.removal, onConfirm = { vm.remove(current.removal) }, onDismiss = dismiss)

            is Question.Unsubscribe -> {
                val message = rememberLast(state.thread?.messages?.firstOrNull { it.id == current.messageId })
                if (message != null) {
                    UnsubscribeDialog(show, message, onConfirm = {
                        val url = message.unsubscribe?.url
                        if (message.unsubscribe?.method == "link" && url != null && LinkRisk.parseHttp(url) != null) open(url)
                        vm.unsubscribe(message.id)
                    }, onDismiss = dismiss)
                }
            }

            is Question.RiskyLink -> RiskyLinkDialog(show, current.warning, onOpen = { open(current.warning.href) }, onDismiss = dismiss)

            is Question.RemoteImages -> RemoteImagesDialog(show, onConfirm = { vm.allowImages(current.messageId) }, onDismiss = dismiss)
        }
    }
}

/** Says how much goes: "this email", or how many of the conversation. */
@Composable
internal fun RemoveDialog(show: Boolean, removal: Removal, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val count = removal.ids.size
    val title =
        if (removal.conversation) {
            pluralStringResource(
                when (removal.kind) {
                    Removal.Kind.Trash -> R.plurals.reader_ask_delete_thread
                    Removal.Kind.Junk -> R.plurals.reader_ask_junk_thread
                    Removal.Kind.Purge -> R.plurals.reader_ask_purge_thread
                },
                count,
                count,
            )
        } else {
            stringResource(
                when (removal.kind) {
                    Removal.Kind.Trash -> R.string.reader_ask_delete
                    Removal.Kind.Junk -> R.string.reader_ask_junk
                    Removal.Kind.Purge -> R.string.reader_ask_purge
                },
            )
        }
    ConfirmDialog(
        show = show,
        title = title,
        summary = if (removal.kind == Removal.Kind.Purge) stringResource(R.string.reader_ask_purge_message) else null,
        confirmText =
        stringResource(
            when (removal.kind) {
                Removal.Kind.Trash -> R.string.reader_delete
                Removal.Kind.Junk -> R.string.reader_junk
                Removal.Kind.Purge -> R.string.reader_delete_forever
            },
        ),
        danger = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun UnsubscribeDialog(show: Boolean, message: MessageDetail, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val info = message.unsubscribe ?: return
    val method =
        stringResource(
            when {
                info.method == "link" && info.fromBody -> R.string.reader_unsub_body_link
                info.method == "one-click" -> R.string.reader_unsub_one_click
                info.method == "mailto" -> R.string.reader_unsub_mailto
                else -> R.string.reader_unsub_link
            },
        )
    val host = if (info.method == "link") info.url?.let { LinkRisk.parseHttp(it)?.host } else null
    ConfirmDialog(
        show = show,
        title = stringResource(R.string.reader_unsub_title, senderName(message)),
        summary = listOfNotNull(method, host?.let { stringResource(R.string.reader_unsub_opens, it) }).joinToString(" · "),
        confirmText = stringResource(if (info.method == "link") R.string.reader_unsub_open_page else R.string.reader_unsubscribe),
        danger = info.method != "link",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

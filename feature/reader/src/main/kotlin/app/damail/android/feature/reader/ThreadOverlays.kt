package app.damail.android.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.Address
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.reader.security.LinkRisk
import app.damail.android.feature.reader.security.LinkWarning
import app.damail.android.feature.reader.ui.AddressSheet
import app.damail.android.feature.reader.ui.ConfirmDialog
import app.damail.android.feature.reader.ui.FolderSheet
import app.damail.android.feature.reader.ui.FollowUpActions
import app.damail.android.feature.reader.ui.FollowUpSheet
import app.damail.android.feature.reader.ui.LabelSheet
import app.damail.android.feature.reader.ui.OverlayState
import app.damail.android.feature.reader.ui.RemoteImagesDialog
import app.damail.android.feature.reader.ui.RiskyLinkDialog
import app.damail.android.feature.reader.ui.senderName
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant

/** Dialogs and sheets the thread screen can show beside the action panel; at most one at a time. */
internal sealed interface Overlay {
    data class RiskyLink(val warning: LinkWarning) : Overlay

    data class RemoteImages(val messageId: Long) : Overlay

    data class Unsubscribe(val message: MessageDetail) : Overlay

    /** [message] null: the whole conversation. */
    data class Purge(val message: MessageDetail?) : Overlay

    /** [message] null: the whole conversation. */
    data class Folders(val message: MessageDetail?) : Overlay

    data class Labels(val message: MessageDetail) : Overlay

    data class Contact(val address: Address) : Overlay

    data class FollowUp(val message: MessageDetail) : Overlay
}

/** Renders [overlay]. Every dialog and sheet closes itself before it acts. */
@Composable
internal fun ThreadOverlays(
    overlay: OverlayState<Overlay>,
    state: ThreadUiState,
    vm: ThreadViewModel,
    push: (Route) -> Unit,
    open: (String) -> Unit,
    copy: (String, Boolean) -> Unit,
) {
    val current = overlay.value ?: return
    val show = overlay.visible
    val dismiss = overlay::dismiss

    // Always the message as it is now, so a label toggled in its sheet shows at once.
    fun live(message: MessageDetail) = state.thread?.messages?.firstOrNull { it.id == message.id } ?: message
    key(overlay.generation) {
        when (current) {
            is Overlay.RiskyLink -> RiskyLinkDialog(show, current.warning, onOpen = { open(current.warning.href) }, onDismiss = dismiss)

            is Overlay.RemoteImages -> RemoteImagesDialog(show, onConfirm = { vm.allowImages(current.messageId) }, onDismiss = dismiss)

            is Overlay.Unsubscribe -> UnsubscribeDialog(show, current.message, onConfirm = {
                val url = current.message.unsubscribe?.url
                if (current.message.unsubscribe?.method == "link" && url != null && LinkRisk.parseHttp(url) != null) open(url)
                vm.unsubscribe(current.message.id)
            }, onDismiss = dismiss)

            is Overlay.Purge -> {
                val count = if (current.message == null) state.thread?.messages?.size ?: 1 else 1
                ConfirmDialog(
                    show = show,
                    title = pluralStringResource(R.plurals.reader_purge, count, count),
                    confirmText = stringResource(R.string.reader_delete_forever),
                    danger = true,
                    onConfirm = { current.message?.let { vm.purgeMessage(it.id) } ?: vm.purge() },
                    onDismiss = dismiss,
                )
            }

            is Overlay.Folders -> Folders(show, current.message, state, vm, dismiss)

            is Overlay.Labels -> {
                LaunchedEffect(Unit) { vm.loadLabels() }
                LabelSheet(
                    show = show,
                    message = live(current.message),
                    subject = state.thread?.subject.orEmpty(),
                    labels = state.labels,
                    onToggle = { label, add -> vm.setLabel(current.message.id, label, add) },
                    onDismiss = dismiss,
                )
            }

            is Overlay.FollowUp -> {
                val id = current.message.id
                FollowUpSheet(
                    show = show,
                    message = live(current.message),
                    now = remember { Instant.now() },
                    actions =
                    remember(id, vm) {
                        FollowUpActions(
                            remindIn = { vm.remindIn(id, it) },
                            remindAt = { vm.remindAt(id, it) },
                            stopWaiting = { vm.stopWaiting(id) },
                            clear = { vm.clearFollowUp(id) },
                        )
                    },
                    onDismiss = dismiss,
                )
            }

            is Overlay.Contact -> {
                val address = current.address.address.orEmpty()
                AddressSheet(
                    show = show,
                    address = current.address,
                    onCopy = { copy(address, false) },
                    onFrom = { push(searchRoute("from", address)) },
                    onTo = { push(searchRoute("to", address)) },
                    onWrite = { push(Route.Compose(to = address)) },
                    onDismiss = dismiss,
                )
            }
        }
    }
}

/** The folders to move one [message], or the whole conversation (null), to. */
@Composable
private fun Folders(show: Boolean, message: MessageDetail?, state: ThreadUiState, vm: ThreadViewModel, dismiss: () -> Unit) {
    val messages = state.thread?.messages.orEmpty()
    // Kept while the sheet closes: the message may be gone from the conversation by then.
    val about = remember { message ?: messages.lastOrNull() } ?: return
    LaunchedEffect(about.accountId) { vm.loadFolders(about.accountId) }
    FolderSheet(
        show = show,
        message = about,
        subject = state.thread?.subject.orEmpty(),
        folders = state.folders[about.accountId],
        current = if (message != null) message.folder else messages.map { it.folder }.distinct().singleOrNull(),
        onPick = { folder -> if (message != null) vm.moveMessage(message.id, folder) else vm.moveTo(folder) },
        onDismiss = dismiss,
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
        confirmText = stringResource(if (info.method == "link") R.string.reader_unsub_open_page else R.string.reader_unsubscribe),
        danger = info.method != "link",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(method, fontSize = 14.sp)
            host?.let {
                Text(
                    stringResource(R.string.reader_unsub_opens, it),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

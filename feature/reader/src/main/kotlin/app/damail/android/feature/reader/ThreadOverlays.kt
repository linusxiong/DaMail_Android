package app.damail.android.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import app.damail.android.core.model.Address
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.reader.ui.AddressSheet
import app.damail.android.feature.reader.ui.FolderSheet
import app.damail.android.feature.reader.ui.FollowUpActions
import app.damail.android.feature.reader.ui.FollowUpSheet
import app.damail.android.feature.reader.ui.LabelSheet
import app.damail.android.feature.reader.ui.OverlayState
import java.time.Instant

/** Sheets the thread screen can show beside the action panel; at most one at a time. Questions are [Question]s. */
internal sealed interface Overlay {
    /** [message] null: the whole conversation. */
    data class Folders(val message: MessageDetail?) : Overlay

    data class Labels(val message: MessageDetail) : Overlay

    data class Contact(val address: Address) : Overlay

    data class FollowUp(val message: MessageDetail) : Overlay
}

/** Renders [overlay]. Every sheet closes itself before it acts or opens a [question]. */
@Composable
internal fun ThreadOverlays(
    overlay: OverlayState<Overlay>,
    state: ThreadUiState,
    vm: ThreadViewModel,
    question: OverlayState<Question>,
    push: (Route) -> Unit,
    copy: (String, Boolean) -> Unit,
) {
    val current = overlay.value ?: return
    val show = overlay.visible
    val dismiss = overlay::dismiss

    // Always the message as it is now, so a label toggled in its sheet shows at once.
    fun live(message: MessageDetail) = state.thread?.messages?.firstOrNull { it.id == message.id } ?: message
    key(overlay.generation) {
        when (current) {
            is Overlay.Folders -> Folders(show, current.message, state, vm, question, dismiss)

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
private fun Folders(
    show: Boolean,
    message: MessageDetail?,
    state: ThreadUiState,
    vm: ThreadViewModel,
    question: OverlayState<Question>,
    dismiss: () -> Unit,
) {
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
        onPick = { folder ->
            val removal = folder.removal
            when {
                removal != null -> question.remove(vm, removal, message?.id, folder)
                message != null -> vm.moveMessage(message.id, folder)
                else -> vm.moveTo(folder)
            }
        },
        onDismiss = dismiss,
    )
}

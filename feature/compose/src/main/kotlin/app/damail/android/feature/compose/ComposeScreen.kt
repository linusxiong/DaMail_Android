package app.damail.android.feature.compose

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.drafts.draftRepository
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.ZoneId
import app.damail.android.core.ui.R as CoreR

/** The composer page: loads or creates the draft, then shows the form for the draft's current state. */
@Composable
internal fun ComposeScreen(route: Route.Compose) {
    // The id survives process death with the route's saved state, so a restored screen opens the draft it
    // created instead of creating another one.
    var knownId by rememberSaveable { mutableStateOf(route.draftId) }
    val vm = graphViewModel { graph ->
        ComposeViewModel(
            graph.draftRepository(),
            ComposeArgs(knownId, route.mode, route.sourceMessageId, route.to, route.cc, route.bcc, route.subject, route.body),
            graph.appScope,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val draftId by vm.draftId.collectAsStateWithLifecycle()
    LaunchedEffect(draftId) { knownId = draftId }

    val pop = rememberPop()
    val navigator = LocalNavigator.current
    val done = state is ComposeUiState.Done
    LaunchedEffect(done) { if (done) pop() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val sources = withContext(Dispatchers.IO) { uris.map { ContentUriSource.resolve(context.contentResolver, it) } }
            vm.attach(sources)
        }
    }

    var showSchedule by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showReject by rememberSaveable { mutableStateOf(false) }

    val ready = state as? ComposeUiState.Ready
    PageScaffold(
        title = ready?.let { titleOf(it) } ?: modeTitle(route.mode),
        subtitle = ready?.takeIf { it.editable }?.let { saveLabel(it.save) }.orEmpty(),
        onBack = pop,
        largeTitle = false,
        actions = {
            if (ready != null &&
                ready.editable
            ) {
                EditActions(ready, vm, onAttach = { picker.launch(arrayOf("*/*")) }, onSchedule = { showSchedule = true })
            }
        },
    ) { padding ->
        when (val s = state) {
            ComposeUiState.Loading, ComposeUiState.Done -> LoadingState(Modifier.padding(padding))

            is ComposeUiState.Failed -> ErrorState(s.error.userMessage(), onRetry = vm::load, modifier = Modifier.padding(padding))

            is ComposeUiState.Ready -> key(s.generation) {
                ComposeForm(
                    ready = s,
                    vm = vm,
                    padding = padding,
                    onDelete = { showDelete = true },
                    onReject = { showReject = true },
                    onOpenThread = { navigator.push(Route.Thread(it)) },
                )
            }
        }
        // Overlays live inside the scaffold: that is where miuix hosts popups, sheets and dialogs.
        if (ready != null) {
            ScheduleSheet(
                show = showSchedule && ready.editable,
                onDismiss = { showSchedule = false },
                onPick = { at ->
                    showSchedule = false
                    vm.send(at)
                },
            )
            DeleteDialog(
                show = showDelete,
                sent = ready.status == DraftStatus.Sent,
                onDismiss = { showDelete = false },
                onConfirm = {
                    showDelete = false
                    vm.delete()
                },
            )
            RejectDialog(
                show = showReject,
                onDismiss = { showReject = false },
                onConfirm = { note ->
                    showReject = false
                    vm.reject(note)
                },
            )
        }
    }
}

@Composable
private fun RowScope.EditActions(ready: ComposeUiState.Ready, vm: ComposeViewModel, onAttach: () -> Unit, onSchedule: () -> Unit) {
    IconButton(onClick = onAttach) { Icon(DamailIcons.Attach, stringResource(R.string.compose_attach)) }
    IconButton(onClick = onSchedule, enabled = !ready.uploading) { Icon(DamailIcons.Schedule, stringResource(R.string.compose_schedule)) }
    when (ready.status) {
        // Approving an agent's mail and resending a failed one say what they do: words, not an icon.
        DraftStatus.Pending, DraftStatus.Failed ->
            TextButton(
                text = stringResource(if (ready.status == DraftStatus.Pending) R.string.compose_approve else R.string.compose_resend),
                onClick = { vm.send() },
                enabled = !ready.uploading,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.padding(horizontal = 12.dp),
            )

        // A plain draft: the send icon, like the rest of the bar (a text button made this bar wider than its title).
        else ->
            IconButton(onClick = { vm.send() }, enabled = !ready.uploading, modifier = Modifier.padding(end = 12.dp)) {
                Icon(
                    DamailIcons.Send,
                    contentDescription = stringResource(R.string.compose_send),
                    tint = MiuixTheme.colorScheme.primary.copy(alpha = if (ready.uploading) 0.38f else 1f),
                )
            }
    }
}

@Composable
private fun modeTitle(mode: ComposeMode): String = stringResource(
    when (mode) {
        ComposeMode.New -> R.string.compose_title_new
        ComposeMode.Reply -> R.string.compose_title_reply
        ComposeMode.ReplyAll -> R.string.compose_title_reply_all
        ComposeMode.Forward -> R.string.compose_title_forward
    },
)

/** Title follows the draft's state; only plain drafts are titled by how they were started. */
@Composable
private fun titleOf(ready: ComposeUiState.Ready): String {
    val scheduled = remember(ready.sendAt) { isScheduled(ready.sendAt) }
    return when (ready.status) {
        DraftStatus.Pending -> stringResource(R.string.compose_status_pending)
        DraftStatus.Rejected -> stringResource(R.string.compose_status_rejected)
        DraftStatus.Failed -> stringResource(R.string.compose_status_failed)
        DraftStatus.Queued -> stringResource(if (scheduled) R.string.compose_status_scheduled else R.string.compose_status_queued)
        DraftStatus.Sending -> stringResource(R.string.compose_status_sending)
        DraftStatus.Sent -> stringResource(R.string.compose_status_sent)
        else -> modeTitle(ready.mode)
    }
}

internal fun isScheduled(sendAt: String?): Boolean {
    val at = Dates.parse(sendAt) ?: return false
    return SchedulePresets.isScheduled(at, Instant.now().atZone(ZoneId.systemDefault()))
}

@Composable
private fun saveLabel(state: SaveState): String = when (state) {
    SaveState.Idle -> ""
    SaveState.Saving -> stringResource(R.string.compose_saving)
    SaveState.Saved -> stringResource(R.string.compose_saved)
    is SaveState.Failed -> stringResource(R.string.compose_save_failed)
}

@Composable
private fun DeleteDialog(show: Boolean, sent: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    OverlayDialog(
        show = show,
        title = stringResource(if (sent) R.string.compose_delete_sent_title else R.string.compose_delete_title),
        summary = if (sent) stringResource(R.string.compose_delete_sent_message) else null,
        onDismissRequest = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(text = stringResource(CoreR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(CoreR.string.common_delete),
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun RejectDialog(show: Boolean, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    OverlayDialog(show = show, title = stringResource(R.string.compose_reject_title), onDismissRequest = onDismiss) {
        TextField(
            value = note,
            onValueChange = { note = it },
            label = stringResource(R.string.compose_reject_note),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(text = stringResource(CoreR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(R.string.compose_reject),
                onClick = { onConfirm(note.takeIf { it.isNotBlank() }) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

package app.damail.android.feature.compose

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.drafts.draftRepository
import app.damail.android.core.model.Address
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.network.api.PeopleApi
import app.damail.android.core.network.apiCall
import app.damail.android.core.ui.component.AlertTextField
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.component.glass.GlassTextButton
import app.damail.android.core.ui.component.glass.glass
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
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.ZoneId
import app.damail.android.core.ui.R as CoreR

private const val ADDRESS_BOOK_PAGE = 100

/** miuix's bottom sheet takes 450 ms to close. */
private const val SHEET_CLOSES_MS = 500

private const val STAGE_HEADER = 0
private const val STAGE_TEXT = 1
private const val STAGE_ALL = 2

/** The composer page: loads or creates the draft, then shows the form for the draft's current state. */
@Composable
internal fun ComposeScreen(route: Route.Compose) {
    // The id survives process death with the route's saved state, so a restored screen opens the draft it
    // created instead of creating another one.
    var knownId by rememberSaveable { mutableStateOf(route.draftId) }
    val vm = graphViewModel { graph ->
        val people = graph.network.service<PeopleApi>()
        ComposeViewModel(
            graph.draftRepository(),
            ComposeArgs(knownId, route.mode, route.sourceMessageId, route.to, route.cc, route.bcc, route.subject, route.body),
            graph.appScope,
            addressBook = { query ->
                apiCall { people.contacts(query = query.ifEmpty { null }, limit = ADDRESS_BOOK_PAGE) }
                    .items.map { Address(name = it.name, address = it.address, alias = it.alias) }
            },
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val draftId by vm.draftId.collectAsStateWithLifecycle()
    LaunchedEffect(draftId) { knownId = draftId }

    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val sources = withContext(Dispatchers.IO) { uris.map { ContentUriSource.resolve(context.contentResolver, it) } }
            vm.attach(sources)
        }
    }
    ComposePage(
        state = state,
        vm = vm,
        onLeave = rememberPop(),
        onAttach = { picker.launch(arrayOf("*/*")) },
        onOpenThread = { navigator.push(Route.Thread(it)) },
    )
}

/** Which sheet or dialog is over the page. */
private enum class Overlay { Options, Schedule, Close, From, Send, Delete, Reject, ToRich }

@Composable
internal fun ComposePage(
    state: ComposeUiState,
    vm: ComposeViewModel,
    onLeave: () -> Unit,
    onAttach: () -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val done = state is ComposeUiState.Done
    LaunchedEffect(done) { if (done) onLeave() }

    val ready = state as? ComposeUiState.Ready
    // One set of editors per copy of the draft: when the server's copy is loaded again they start over from it.
    val form = ready?.let { key(it.generation) { rememberComposeFormState(it, vm) } }
    // A mail started here opens with the cursor in it, as in Mail; an existing draft opens for reading. Only once: the form is
    // rebuilt when the server's copy is loaded again (after an undo), and that must not raise the keyboard.
    var focusTaken by rememberSaveable { mutableStateOf(false) }
    // A reply, a forward and a contact's "write" come from a sheet that is still closing here, and miuix puts the keyboard
    // away once a sheet is gone, whoever raised it: the first field has to wait for that. Timed in frames, like the sheet.
    var sheetClosed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        animate(0f, 1f, animationSpec = tween(SHEET_CLOSES_MS)) { _, _ -> }
        sheetClosed = true
    }
    var overlay by rememberSaveable { mutableStateOf<Overlay?>(null) }
    // Kept while its dialog closes: by then the mail is on its way and there is nothing left to ask.
    var question by rememberSaveable { mutableStateOf(SendQuestion.NoSubject) }
    var picking by rememberSaveable { mutableStateOf<RecipientField?>(null) }
    val focus = LocalFocusManager.current
    // The form usually arrives while the page is still sliding in, and all of it is too much for one frame: the header
    // comes first, the text and what follows it one frame later, then the tools and what only opens on a tap. Saved, so a
    // page that comes back is complete at once: its scroll position would be cut to the shorter first version.
    var stage by rememberSaveable { mutableIntStateOf(STAGE_HEADER) }
    if (form != null && stage < STAGE_ALL) {
        LaunchedEffect(Unit) {
            while (stage < STAGE_ALL) {
                withFrameNanos { }
                stage++
            }
        }
    }

    fun show(next: Overlay) {
        focus.clearFocus()
        overlay = next
    }

    fun send() {
        form?.commit()
        focus.clearFocus()
        val asked = vm.questionBeforeSending() ?: return vm.send()
        question = asked
        show(Overlay.Send)
    }

    PageScaffold(
        title = "",
        onBack = null,
        style = PageStyle.Plain,
        largeTitle = false,
        navigationIcon = {
            IconButton(
                onClick = {
                    form?.commit()
                    if (vm.asksOnClose) show(Overlay.Close) else onLeave()
                },
            ) {
                Icon(DamailIcons.Close, stringResource(R.string.compose_close), Modifier.size(24.dp))
            }
        },
        groupActions = false,
        actions = {
            if (ready != null && form != null) {
                BarActions(ready, form, onSend = { send() }, onOptions = { show(Overlay.Options) }, onDelete = { show(Overlay.Delete) })
            }
        },
        bottomToolbar = if (stage < STAGE_ALL) null else toolbar(ready, form, vm, onAttach),
    ) { padding ->
        when (state) {
            ComposeUiState.Loading, ComposeUiState.Done -> LoadingState(Modifier.padding(padding))

            is ComposeUiState.Failed -> ErrorState(state.error.userMessage(), onRetry = vm::load, modifier = Modifier.padding(padding))

            is ComposeUiState.Ready -> if (form != null) {
                key(state.generation) {
                    ComposeForm(
                        ready = state,
                        vm = vm,
                        form = form,
                        padding = padding,
                        complete = stage >= STAGE_TEXT,
                        takeFocus = !focusTaken && vm.startedHere && (sheetClosed || state.startsEmpty),
                        onFocusTaken = { focusTaken = true },
                        onOpenThread = onOpenThread,
                        onPickFrom = { show(Overlay.From) },
                        onPickContact = {
                            focus.clearFocus()
                            picking = it
                        },
                    )
                }
            }
        }
        // Overlays live inside the scaffold: that is where miuix hosts popups, sheets and dialogs.
        if (ready != null && form != null && stage >= STAGE_ALL) {
            Overlays(ready, vm, form, overlay, question, onOverlay = { overlay = it }, onLeave = onLeave)
            val field = picking
            // Kept while the sheet slides out, when nothing is being picked any more.
            var shown by remember { mutableStateOf(RecipientField.To) }
            if (field != null && field != shown) shown = field
            ContactPicker(
                show = field != null && ready.editable,
                recipients = ready.recipients(shown),
                load = vm::addressBook,
                onChange = { vm.setRecipients(shown, it) },
                onDismiss = { picking = null },
            )
        }
    }
}

/** The glass over the bottom edge: the tools while the mail can be edited, the undo window after it was sent. */
@Composable
private fun toolbar(
    ready: ComposeUiState.Ready?,
    form: ComposeFormState?,
    vm: ComposeViewModel,
    onAttach: () -> Unit,
): (@Composable RowScope.() -> Unit)? {
    val phase = ready?.send
    return when {
        ready == null || form == null -> null
        phase is SendPhase.Queued -> ({ UndoBar(phase, onUndo = vm::cancelQueued, onFinish = vm::finish, Modifier.followKeyboard()) })
        ready.editable -> ({ ComposeToolbar(ready, form, onAttach) })
        else -> null
    }
}

@Composable
private fun BarActions(
    ready: ComposeUiState.Ready,
    form: ComposeFormState,
    onSend: () -> Unit,
    onOptions: () -> Unit,
    onDelete: () -> Unit,
) {
    if (ready.send is SendPhase.Sending) {
        Box(Modifier.glass().size(GlassDefaults.BarButton), contentAlignment = Alignment.Center) {
            InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary)
        }
        return
    }
    if (ready.status == DraftStatus.Sent) {
        GlassIconButton(DamailIcons.Delete, stringResource(R.string.compose_delete_record), onDelete)
        return
    }
    if (!ready.editable) return
    GlassIconButton(DamailIcons.More, stringResource(CoreR.string.common_more), onOptions)
    val sendable = form.canSend(ready)
    when (ready.status) {
        // Approving an agent's mail and resending a failed one say what they do: words, not an icon.
        DraftStatus.Pending, DraftStatus.Failed -> GlassTextButton(
            stringResource(if (ready.status == DraftStatus.Pending) R.string.compose_approve else R.string.compose_resend),
            onSend,
            enabled = sendable,
            prominent = sendable,
        )

        else -> GlassIconButton(
            DamailIcons.ArrowUp,
            stringResource(R.string.compose_send),
            onSend,
            enabled = sendable,
            prominent = sendable,
        )
    }
}

@Composable
private fun Overlays(
    ready: ComposeUiState.Ready,
    vm: ComposeViewModel,
    form: ComposeFormState,
    overlay: Overlay?,
    question: SendQuestion,
    onOverlay: (Overlay?) -> Unit,
    onLeave: () -> Unit,
) {
    val dismiss = { onOverlay(null) }
    OptionsSheet(
        show = overlay == Overlay.Options && ready.editable,
        ready = ready,
        vm = vm,
        onDismiss = dismiss,
        onSchedule = { onOverlay(Overlay.Schedule) },
        onSource = { source ->
            if (source) {
                form.body.toSource()
                vm.setSourceView(true)
            } else {
                onOverlay(Overlay.ToRich)
            }
        },
        onReject = { onOverlay(Overlay.Reject) },
        onDelete = { onOverlay(Overlay.Delete) },
    )
    ScheduleSheet(
        show = overlay == Overlay.Schedule && ready.editable,
        onDismiss = dismiss,
        onPick = { at ->
            dismiss()
            form.commit()
            vm.send(at)
        },
    )
    SendDialog(
        show = overlay == Overlay.Send && ready.editable,
        question = question,
        onDismiss = dismiss,
        onConfirm = {
            dismiss()
            vm.send()
        },
    )
    CloseSheet(
        show = overlay == Overlay.Close,
        onDismiss = dismiss,
        onDelete = {
            dismiss()
            vm.delete()
        },
        onSave = {
            dismiss()
            onLeave()
        },
    )
    FromSheet(
        show = overlay == Overlay.From && ready.editable,
        ready = ready,
        onDismiss = dismiss,
        onPick = {
            vm.setFrom(it.accountId, it.alias)
            dismiss()
        },
    )
    DeleteDialog(
        show = overlay == Overlay.Delete,
        sent = ready.status == DraftStatus.Sent,
        onDismiss = dismiss,
        onConfirm = {
            dismiss()
            vm.delete()
        },
    )
    RejectDialog(
        show = overlay == Overlay.Reject,
        onDismiss = dismiss,
        onConfirm = { note ->
            dismiss()
            vm.reject(note)
        },
    )
    SwitchToRichDialog(
        show = overlay == Overlay.ToRich,
        onDismiss = dismiss,
        onConfirm = {
            dismiss()
            form.body.toRich()
            vm.setSourceView(false)
        },
    )
    LinkDialog(
        show = form.showLink,
        rich = form.body.rich,
        onDismiss = {
            form.showLink = false
            // Back to writing; the format buttons only show while the cursor is in the body.
            form.body.focus.requestFocus()
        },
    )
}

internal fun isScheduled(sendAt: String?): Boolean {
    val at = Dates.parse(sendAt) ?: return false
    return SchedulePresets.isScheduled(at, Instant.now().atZone(ZoneId.systemDefault()))
}

@Composable
private fun SendDialog(show: Boolean, question: SendQuestion, onDismiss: () -> Unit, onConfirm: () -> Unit) = AppAlert(
    show = show,
    title = stringResource(
        when (question) {
            SendQuestion.NoSubject -> R.string.compose_ask_no_subject
            SendQuestion.NoAttachment -> R.string.compose_ask_no_attachment
            SendQuestion.NoSubjectNorAttachment -> R.string.compose_ask_no_subject_attachment
            SendQuestion.Approve -> R.string.compose_ask_approve
        },
    ),
    message = when (question) {
        SendQuestion.NoAttachment, SendQuestion.NoSubjectNorAttachment -> stringResource(R.string.compose_ask_attachment_mentioned)
        SendQuestion.NoSubject, SendQuestion.Approve -> null
    },
    confirmText = stringResource(R.string.compose_send),
    onConfirm = onConfirm,
    onDismissRequest = onDismiss,
)

@Composable
private fun DeleteDialog(show: Boolean, sent: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) = AppAlert(
    show = show,
    title = stringResource(if (sent) R.string.compose_delete_sent_title else R.string.compose_delete_title),
    message = stringResource(if (sent) R.string.compose_delete_sent_message else R.string.compose_delete_message),
    confirmText = stringResource(CoreR.string.common_delete),
    onConfirm = onConfirm,
    onDismissRequest = onDismiss,
    destructive = true,
)

@Composable
private fun RejectDialog(show: Boolean, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AppAlert(
        show = show,
        title = stringResource(R.string.compose_reject_title),
        confirmText = stringResource(R.string.compose_reject),
        onConfirm = { onConfirm(note.takeIf { it.isNotBlank() }) },
        onDismissRequest = onDismiss,
        destructive = true,
    ) {
        // No keyboard by itself: this opens from a sheet that is still closing and would put it away again.
        AlertTextField(note, { note = it }, stringResource(R.string.compose_reject_note), singleLine = false, autoFocus = false)
    }
}

@Composable
private fun SwitchToRichDialog(show: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) = AppAlert(
    show = show,
    title = stringResource(R.string.compose_switch_rich_title),
    message = stringResource(R.string.compose_switch_rich_message),
    confirmText = stringResource(R.string.compose_switch),
    onConfirm = onConfirm,
    onDismissRequest = onDismiss,
)

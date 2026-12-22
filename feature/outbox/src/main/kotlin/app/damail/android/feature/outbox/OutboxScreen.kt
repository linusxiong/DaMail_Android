package app.damail.android.feature.outbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.drafts.draftRepository
import app.damail.android.core.ui.component.AlertTextField
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.component.rememberLast
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

private const val HEADER_TYPE = 0
private const val ROW_TYPE = 1

@Composable
internal fun OutboxScreen() = OutboxPage(graphViewModel { graph -> OutboxViewModel(graph.draftRepository(), graph.liveEvents.events) })

@Composable
internal fun OutboxPage(vm: OutboxViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var rejecting by rememberSaveable { mutableStateOf<Long?>(null) }
    var rejectNote by rememberSaveable { mutableStateOf("") }
    val calls = remember(vm, navigator) {
        RowCallbacks(
            open = { id -> navigator.push(Route.Compose(draftId = id)) },
            onReject = {
                rejecting = it
                rejectNote = ""
            },
            onCancel = vm::cancel,
            onRetry = vm::retry,
            onDelete = { deleting = it },
        )
    }

    PageScaffold(
        title = stringResource(R.string.outbox_title),
        onBack = rememberPop(),
        style = PageStyle.Plain,
        groupActions = false,
        actions = {
            GlassIconButton(
                DamailIcons.Refresh,
                stringResource(CoreR.string.common_refresh),
                onClick = { vm.refresh() },
                enabled = !state.refreshing,
            )
        },
    ) { padding ->
        when {
            !state.loaded && state.error == null -> LoadingState(Modifier.padding(padding))

            state.sections.isEmpty() && state.error != null -> ErrorState(state.error!!.userMessage(), onRetry = {
                vm.refresh()
            }, modifier = Modifier.padding(padding))

            state.sections.isEmpty() -> EmptyState(stringResource(CoreR.string.common_empty), Modifier.padding(padding))

            else -> OutboxList(
                state = state,
                padding = padding,
                calls = calls,
                onDismissError = vm::dismissError,
            )
        }
        // Dialogs live inside the scaffold: that is where miuix hosts them. A row that is gone, or no longer waiting, has
        // nothing left to ask about: the dialog closes by itself.
        val deletable = state.kindOf(deleting)
        DeleteDialog(
            show = deletable != null,
            sent = rememberLast(deletable) == SectionKind.Sent,
            onDismiss = { deleting = null },
            onConfirm = {
                deleting?.let(vm::delete)
                deleting = null
            },
        )
        RejectDialog(
            show = state.kindOf(rejecting) == SectionKind.Pending,
            note = rejectNote,
            onNote = { rejectNote = it },
            onDismiss = { rejecting = null },
            onConfirm = {
                rejecting?.let { vm.reject(it, rejectNote.takeIf(String::isNotBlank)) }
                rejecting = null
            },
        )
    }
}

private fun OutboxUiState.kindOf(id: Long?): SectionKind? = sections.firstOrNull { s -> s.rows.any { it.id == id } }?.kind

@Composable
internal fun OutboxList(state: OutboxUiState, padding: PaddingValues, calls: RowCallbacks, onDismissError: () -> Unit) {
    // Texts are resolved once here: list items must not read composition locals.
    val labels = rememberOutboxLabels()
    val list = rememberLazyListState()
    // The row whose hidden buttons are uncovered; scrolling away covers them again.
    var openRow by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (it) openRow = null } }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp),
    ) {
        // Always there, empty or not: a list keeps its first row in place, so a row added above it would be behind the title.
        item(key = ERROR_KEY, contentType = HEADER_TYPE) {
            state.actionError?.let { error ->
                Text(
                    error.userMessage(),
                    color = MiuixTheme.colorScheme.error,
                    fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().clickable(
                        onClick = onDismissError,
                    ).padding(horizontal = PageMargin, vertical = 14.dp),
                )
            }
        }
        state.sections.forEach { section ->
            item(key = -(section.kind.ordinal + 1L), contentType = HEADER_TYPE) {
                SectionTitle(sectionTitle(section.kind), Modifier.semantics { heading() })
            }
            itemsIndexed(section.rows, key = { _, row -> row.id }, contentType = { _, _ -> ROW_TYPE }) { index, row ->
                DraftRow(
                    row = row,
                    labels = labels,
                    busy = row.id in state.busy,
                    last = index == section.rows.lastIndex,
                    actionsOpen = openRow == row.id,
                    onActionsOpen = { open ->
                        if (open) {
                            openRow = row.id
                        } else if (openRow == row.id) {
                            openRow = null
                        }
                    },
                    calls = calls,
                )
            }
        }
    }
}

private const val ERROR_KEY = Long.MIN_VALUE

@Composable
private fun sectionTitle(kind: SectionKind): String = stringResource(
    when (kind) {
        SectionKind.Pending -> R.string.outbox_section_pending
        SectionKind.Queued -> R.string.outbox_section_queued
        SectionKind.Failed -> R.string.outbox_section_failed
        SectionKind.Drafts -> R.string.outbox_section_drafts
        SectionKind.Rejected -> R.string.outbox_section_rejected
        SectionKind.Sent -> R.string.outbox_section_sent
    },
)

@Composable
private fun DeleteDialog(show: Boolean, sent: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) = AppAlert(
    show = show,
    title = stringResource(if (sent) R.string.outbox_delete_sent_title else R.string.outbox_delete_title),
    message = stringResource(if (sent) R.string.outbox_delete_sent_message else R.string.outbox_delete_message),
    confirmText = stringResource(CoreR.string.common_delete),
    onConfirm = onConfirm,
    onDismissRequest = onDismiss,
    destructive = true,
)

@Composable
private fun RejectDialog(show: Boolean, note: String, onNote: (String) -> Unit, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AppAlert(
        show = show,
        title = stringResource(R.string.outbox_reject_title),
        confirmText = stringResource(R.string.outbox_reject),
        onConfirm = onConfirm,
        onDismissRequest = onDismiss,
        destructive = true,
    ) {
        AlertTextField(note, onNote, stringResource(R.string.outbox_reject_note), singleLine = false)
    }
}

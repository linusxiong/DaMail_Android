package app.damail.android.feature.outbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.drafts.draftRepository
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

private const val HEADER_TYPE = 0
private const val ROW_TYPE = 1

@Composable
internal fun OutboxScreen() {
    val vm = graphViewModel { graph -> OutboxViewModel(graph.draftRepository(), graph.liveEvents.events) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val open: (Long) -> Unit = { id -> navigator.push(Route.Compose(draftId = id)) }

    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var rejecting by rememberSaveable { mutableStateOf<Long?>(null) }

    PageScaffold(
        title = stringResource(R.string.outbox_title),
        onBack = rememberPop(),
        actions = {
            IconButton(onClick = { vm.refresh() }, enabled = !state.refreshing) {
                Icon(DamailIcons.Refresh, stringResource(CoreR.string.common_refresh))
            }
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
                open = open,
                onReject = { rejecting = it },
                onCancel = vm::cancel,
                onRetry = vm::retry,
                onDelete = { deleting = it },
                onDismissError = vm::dismissError,
            )
        }
        // Dialogs live inside the scaffold: that is where miuix hosts them.
        DeleteDialog(
            id = deleting,
            sent = state.sections.any { s -> s.kind == SectionKind.Sent && s.rows.any { it.id == deleting } },
            onDismiss = { deleting = null },
            onConfirm = {
                deleting?.let(vm::delete)
                deleting = null
            },
        )
        RejectDialog(
            id = rejecting,
            onDismiss = { rejecting = null },
            onConfirm = { note ->
                rejecting?.let { vm.reject(it, note) }
                rejecting = null
            },
        )
    }
}

@Composable
internal fun OutboxList(
    state: OutboxUiState,
    padding: PaddingValues,
    open: (Long) -> Unit,
    onReject: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onDismissError: () -> Unit,
) {
    // Texts are resolved once here: list items must not read composition locals.
    val labels = rememberOutboxLabels()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = padding.calculateTopPadding(),
            bottom =
            padding.calculateBottomPadding() + 16.dp,
        ),
    ) {
        state.actionError?.let { error ->
            item(key = ERROR_KEY, contentType = HEADER_TYPE) {
                Text(
                    error.userMessage(),
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onDismissError).padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        state.sections.forEach { section ->
            item(key = -(section.kind.ordinal + 1L), contentType = HEADER_TYPE) { SmallTitle(text = sectionTitle(section.kind)) }
            items(section.rows, key = { it.id }, contentType = { ROW_TYPE }) { row ->
                DraftRow(
                    row = row,
                    labels = labels,
                    busy = row.id in state.busy,
                    open = open,
                    onReject = onReject,
                    onCancel = onCancel,
                    onRetry = onRetry,
                    onDelete = onDelete,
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
private fun DeleteDialog(id: Long?, sent: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    OverlayDialog(
        show = id != null,
        title = stringResource(if (sent) R.string.outbox_delete_sent_title else R.string.outbox_delete_title),
        summary = if (sent) stringResource(R.string.outbox_delete_sent_message) else null,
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
private fun RejectDialog(id: Long?, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    var note by rememberSaveable(id) { mutableStateOf("") }
    OverlayDialog(show = id != null, title = stringResource(R.string.outbox_reject_title), onDismissRequest = onDismiss) {
        TextField(
            value = note,
            onValueChange = { note = it },
            label = stringResource(R.string.outbox_reject_note),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(text = stringResource(CoreR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(R.string.outbox_reject),
                onClick = { onConfirm(note.takeIf { it.isNotBlank() }) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

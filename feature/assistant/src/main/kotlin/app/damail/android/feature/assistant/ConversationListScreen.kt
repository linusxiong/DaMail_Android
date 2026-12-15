package app.damail.android.feature.assistant

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.damail.android.core.model.AssistantConversationSummary
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PullRefresh
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MainTab
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownColors
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import app.damail.android.core.ui.R as CoreR

/** What the open dialog is about; kept after dismissal so the dialog can finish its exit animation. */
internal enum class DialogKind { Rename, Delete }

/** Assistant tab root: the conversations, newest first. Tap opens, long-press offers rename and delete. */
@Composable
fun AssistantTab(bottomInset: Dp) {
    val vm = graphViewModel { ConversationListViewModel(it.assistantRepository()) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current

    // Conversations also change on the web and the server sends no event for them: fetch whenever this tab is in
    // front (tab selected, app back from the background, back from a chat). Cheap GET; the cached list stays meanwhile.
    // The pager keeps every tab composed, so a one-off effect here would run once per launch.
    val selected = navigator.tab == MainTab.Assistant
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, selected, lifecycle) {
        if (selected) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.refresh() }
    }
    state.actionError?.let { error ->
        val text = error.userMessage()
        LaunchedEffect(error) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            vm.dismissActionError()
        }
    }

    var dialogTarget by remember { mutableStateOf<AssistantConversationSummary?>(null) }
    var dialogKind by remember { mutableStateOf(DialogKind.Rename) }
    var dialogShown by remember { mutableStateOf(false) }

    PageScaffold(
        title = stringResource(R.string.assistant_title),
        onBack = null,
        bottomInset = bottomInset,
        actions = {
            IconButton(onClick = { navigator.push(Route.AssistantChat()) }, modifier = Modifier.padding(end = 12.dp)) {
                Icon(DamailIcons.Add, contentDescription = stringResource(R.string.assistant_new_chat))
            }
        },
    ) { padding ->
        val conversations = state.conversations
        when {
            state.error != null -> ErrorState(state.error!!.userMessage(), onRetry = vm::refresh, modifier = Modifier.padding(padding))

            conversations == null -> LoadingState(Modifier.padding(padding))

            conversations.isEmpty() -> EmptyState(stringResource(R.string.assistant_empty), Modifier.padding(padding))

            else ->
                ConversationList(
                    conversations = conversations,
                    padding = padding,
                    onRefresh = vm::refreshNow,
                    onOpen = { navigator.push(Route.AssistantChat(conversationId = it)) },
                    onRename = {
                        dialogTarget = it
                        dialogKind = DialogKind.Rename
                        dialogShown = true
                    },
                    onDelete = {
                        dialogTarget = it
                        dialogKind = DialogKind.Delete
                        dialogShown = true
                    },
                )
        }
    }

    val target = dialogTarget
    if (target != null) {
        when (dialogKind) {
            DialogKind.Rename ->
                RenameDialog(
                    show = dialogShown,
                    current = target.title,
                    onConfirm = { vm.rename(target.id, it) },
                    onDismiss = { dialogShown = false },
                )

            DialogKind.Delete ->
                DeleteDialog(
                    show = dialogShown,
                    title = target.title,
                    onConfirm = { vm.delete(target.id) },
                    onDismiss = { dialogShown = false },
                )
        }
    }
}

@Composable
private fun ConversationList(
    conversations: List<AssistantConversationSummary>,
    padding: PaddingValues,
    onRefresh: suspend () -> Unit,
    onOpen: (Long) -> Unit,
    onRename: (AssistantConversationSummary) -> Unit,
    onDelete: (AssistantConversationSummary) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val contentPadding =
        PaddingValues(
            start = padding.calculateStartPadding(direction) + 12.dp,
            top = padding.calculateTopPadding() + 4.dp,
            end = padding.calculateEndPadding(direction) + 12.dp,
            bottom = padding.calculateBottomPadding() + 8.dp,
        )
    val menuColors = DropdownDefaults.dropdownColors()
    val rename = stringResource(R.string.assistant_rename)
    val delete = stringResource(CoreR.string.common_delete)
    val listState = rememberLazyListState()
    ScrollToTopOnTabReselect(listState)
    PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(conversations, key = { it.id }, contentType = { CONTENT_CONVERSATION }) { conversation ->
                ConversationRow(conversation, rename, delete, menuColors, onOpen, onRename, onDelete)
            }
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: AssistantConversationSummary,
    renameLabel: String,
    deleteLabel: String,
    menuColors: DropdownColors,
    onOpen: (Long) -> Unit,
    onRename: (AssistantConversationSummary) -> Unit,
    onDelete: (AssistantConversationSummary) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val date = remember(conversation.updatedAt) { Dates.short(conversation.updatedAt) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        // miuix cards have no inner margin by default: without it the row is a thin strip with text on the edge.
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true,
        onClick = { onOpen(conversation.id) },
        onLongPress = { menu = true },
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                conversation.title,
                Modifier.weight(1f),
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(12.dp))
            Text(date, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        // Anchored to this row by miuix: the popup opens where the row is.
        val entries =
            remember(conversation, renameLabel, deleteLabel) {
                listOf(
                    DropdownEntry(
                        listOf(
                            DropdownItem(renameLabel, onClick = { onRename(conversation) }),
                            DropdownItem(deleteLabel, onClick = { onDelete(conversation) }),
                        ),
                    ),
                )
            }
        OverlayDropdownPopup(
            entries = entries,
            show = menu,
            onDismiss = { menu = false },
            onDismissFinished = {},
            maxHeight = null,
            dropdownColors = menuColors,
            renderInRootScaffold = true,
        )
    }
}

@Composable
internal fun RenameDialog(show: Boolean, current: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var title by remember(current, show) { mutableStateOf(current) }
    OverlayDialog(show = show, title = stringResource(R.string.assistant_rename_title), onDismissRequest = onDismiss) {
        TextField(
            value = title,
            onValueChange = { title = it.take(MAX_TITLE) },
            label = stringResource(R.string.assistant_conversation_title),
            useLabelAsPlaceholder = true,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(text = stringResource(CoreR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(CoreR.string.common_save),
                enabled = title.isNotBlank() && title.trim() != current,
                onClick = {
                    onConfirm(title)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
internal fun DeleteDialog(show: Boolean, title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    OverlayDialog(show = show, title = stringResource(R.string.assistant_delete_title), summary = title, onDismissRequest = onDismiss) {
        Row(horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(text = stringResource(CoreR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(CoreR.string.common_delete),
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

// The server caps titles at 60 characters.
private const val MAX_TITLE = 60
private const val CONTENT_CONVERSATION = 0

package app.damail.android.feature.assistant

import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.PullRefresh
import app.damail.android.core.ui.component.RowChevron
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MainTab
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.userMessage
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import app.damail.android.core.ui.R as CoreR

/** What the open dialog is about; kept after dismissal so the dialog can finish its exit animation. */
internal enum class DialogKind { Rename, Delete }

/** Assistant tab root: the conversations, newest first. Tap opens; a swipe or a long press offers rename and delete. */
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

    val showDialog: (DialogKind, AssistantConversationSummary) -> Unit =
        remember {
            { kind, conversation ->
                dialogTarget = conversation
                dialogKind = kind
                dialogShown = true
            }
        }
    val actions =
        remember(vm, navigator) {
            ConversationActions(
                onOpen = { navigator.push(Route.AssistantChat(conversationId = it)) },
                onRename = { showDialog(DialogKind.Rename, it) },
                onDelete = { showDialog(DialogKind.Delete, it) },
                knownExcerpt = vm::knownExcerpt,
                excerpt = vm::excerpt,
            )
        }

    PageScaffold(
        title = stringResource(R.string.assistant_title),
        onBack = null,
        style = PageStyle.Plain,
        bottomInset = bottomInset,
        groupActions = false,
        actions = {
            GlassIconButton(DamailIcons.Add, stringResource(R.string.assistant_new_chat), onClick = {
                navigator.push(Route.AssistantChat())
            })
        },
    ) { padding ->
        val conversations = state.conversations
        when {
            state.error != null -> ErrorState(state.error!!.userMessage(), onRetry = vm::refresh, modifier = Modifier.padding(padding))
            conversations == null -> LoadingState(Modifier.padding(padding))
            conversations.isEmpty() -> EmptyState(stringResource(R.string.assistant_empty), Modifier.padding(padding))
            else -> ConversationList(conversations, actions, padding, onRefresh = vm::refreshNow)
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

/** What a row can do; one instance per screen so rows are skipped while it is unchanged. */
internal class ConversationActions(
    val onOpen: (Long) -> Unit,
    val onRename: (AssistantConversationSummary) -> Unit,
    val onDelete: (AssistantConversationSummary) -> Unit,
    /** The excerpt already known for a conversation, for the first frame of its row. */
    val knownExcerpt: (AssistantConversationSummary) -> String?,
    val excerpt: suspend (AssistantConversationSummary) -> String?,
)

/**
 * Plain rows under day headings, like Notes and Messages on iOS. A row shows its title, when it was last used and the
 * start of the last message; swiping it to the start or a long press offers rename and delete.
 */
@Composable
internal fun ConversationList(
    conversations: List<AssistantConversationSummary>,
    actions: ConversationActions,
    padding: PaddingValues,
    onRefresh: suspend () -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val contentPadding =
        PaddingValues(
            start = padding.calculateStartPadding(direction),
            top = padding.calculateTopPadding(),
            end = padding.calculateEndPadding(direction),
            bottom = padding.calculateBottomPadding() + 8.dp,
        )
    val today = rememberToday()
    val groups = remember(conversations, today) { groupConversations(conversations, today) }
    val listState = rememberLazyListState()
    val openRow = remember { SwipeOpenRow() }
    LaunchedEffect(listState, openRow) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling -> if (scrolling) openRow.key = null }
    }
    ScrollToTopOnTabReselect(listState)
    PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
            groups.forEachIndexed { index, group ->
                // The first heading keeps its key whatever it says: the list holds on to the first visible key, so a
                // section that appears above it ("Today", after midnight or a question asked on the web) stays in view.
                item(key = if (index == 0) FIRST_HEADING else group.age, contentType = CONTENT_HEADING) { SectionTitle(group.age.title()) }
                itemsIndexed(group.conversations, key = { _, it -> it.id }, contentType = { _, _ -> CONTENT_CONVERSATION }) { i, it ->
                    ConversationRow(it, group.age, actions, openRow, divider = i < group.conversations.lastIndex)
                }
            }
        }
    }
}

/** The current date; changes while the app stays open past midnight or comes back the next day. */
@Composable
private fun rememberToday(): LocalDate {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val today by produceState(LocalDate.now(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val now = ZonedDateTime.now()
                value = now.toLocalDate()
                delay(Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).toMillis() + 1)
            }
        }
    }
    return today
}

@Composable
private fun ConversationAge.title(): String = stringResource(
    when (this) {
        ConversationAge.Today -> R.string.assistant_today
        ConversationAge.Yesterday -> R.string.assistant_yesterday
        ConversationAge.PastWeek -> R.string.assistant_past_week
        ConversationAge.Earlier -> R.string.assistant_earlier
    },
)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .padding(start = PageMargin, end = PageMargin, top = 18.dp, bottom = 4.dp)
            .semantics { heading() },
        fontSize = 20.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun ConversationRow(
    conversation: AssistantConversationSummary,
    age: ConversationAge,
    actions: ConversationActions,
    openRow: SwipeOpenRow,
    divider: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    val rename = stringResource(R.string.assistant_rename)
    val delete = stringResource(CoreR.string.common_delete)
    val renameIcon = DamailIcons.Pencil
    val deleteIcon = DamailIcons.Delete
    val swipe =
        remember(conversation, actions, rename, delete, renameIcon, deleteIcon) {
            listOf(
                SwipeAction(renameIcon, rename, AppleColors.Gray) { actions.onRename(conversation) },
                SwipeAction(deleteIcon, delete, AppleColors.Red) { actions.onDelete(conversation) },
            )
        }
    val locale = LocalLocale.current.platformLocale
    val time = remember(conversation.updatedAt, age, locale) { conversationTime(conversation.updatedAt, age, locale) }
    // Only rows on screen ask for their excerpt; the old one stays until a changed conversation has its new one.
    val excerpt by produceState(actions.knownExcerpt(conversation).orEmpty(), conversation.id, conversation.updatedAt) {
        actions.excerpt(conversation)?.let { value = it }
    }
    SwipeActionRow(conversation.id, openRow, swipe, divider, onClick = { actions.onOpen(conversation.id) }) { onClick ->
        Box {
            ConversationText(
                conversation.title,
                time,
                excerpt,
                Modifier.combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(CoreR.string.common_more),
                    onLongClick = { menu = true },
                    onClick = onClick,
                ),
            )
            // The menu lines up with its parent: the text column, not the full-width row, or it touches the screen edge.
            Box(Modifier.matchParentSize().padding(horizontal = PageMargin)) {
                RowMenu(menu, rename, delete, conversation, actions, onDismiss = { menu = false })
            }
        }
    }
}

/** Title and time on the first line, the excerpt on the second; both lines are always there, so rows are equally tall. */
@Composable
private fun ConversationText(title: String, time: String, excerpt: String, modifier: Modifier) {
    val subdued = MiuixTheme.colorScheme.onSurfaceVariantSummary
    // Lines with Chinese characters come out taller than their line height; the minimum makes every row that tall.
    val (first, second) = with(LocalDensity.current) { 25.sp.toDp() to 22.sp.toDp() }
    Column(modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 11.dp)) {
        Row(Modifier.heightIn(min = first), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f),
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(time, Modifier.padding(start = 12.dp), fontSize = 15.sp, lineHeight = 22.sp, color = subdued, maxLines = 1)
            RowChevron(Modifier.padding(start = 2.dp))
        }
        Box(Modifier.heightIn(min = second), contentAlignment = Alignment.CenterStart) {
            Text(excerpt, fontSize = 15.sp, lineHeight = 20.sp, color = subdued, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RowMenu(
    show: Boolean,
    rename: String,
    delete: String,
    conversation: AssistantConversationSummary,
    actions: ConversationActions,
    onDismiss: () -> Unit,
) {
    val entries =
        remember(conversation, actions, rename, delete) {
            listOf(
                DropdownEntry(
                    listOf(
                        DropdownItem(rename, onClick = { actions.onRename(conversation) }),
                        DropdownItem(delete, onClick = { actions.onDelete(conversation) }),
                    ),
                ),
            )
        }
    OverlayDropdownPopup(
        entries = entries,
        show = show,
        onDismiss = onDismiss,
        onDismissFinished = {},
        maxHeight = null,
        dropdownColors = DropdownDefaults.dropdownColors(),
        renderInRootScaffold = true,
    )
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
private const val CONTENT_HEADING = 1
private const val FIRST_HEADING = "first heading"

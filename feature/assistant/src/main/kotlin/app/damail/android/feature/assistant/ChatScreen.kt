package app.damail.android.feature.assistant

import android.content.ClipData
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalGroupColor
import app.damail.android.core.ui.util.userMessage
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/** One chat. The ViewModel is scoped to the route, so a running answer survives recomposition and rotation. */
@Composable
fun ChatScreen(route: Route.AssistantChat) {
    val vm =
        graphViewModel {
            ChatViewModel(
                it.assistantRepository(),
                it.assistantPreferences(),
                route.conversationId,
                route.contextThreadId,
                prepare = MarkdownCache::prepare,
            )
        }
    val chat = vm.state.collectAsStateWithLifecycle()
    // Everything but the messages: an answer being written changes those twenty times a second, and the bars and
    // menus around them must not be composed for each new word. Only [ChatContent] reads them.
    val state by remember(chat) { derivedStateOf { chat.value.copy(messages = emptyList()) } }
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    val openCitation: (Long) -> Unit =
        remember(vm, navigator, context, scope) {
            { id ->
                scope.launch {
                    val threadId = vm.threadOfCitedMessage(id)
                    if (threadId != null) {
                        navigator.push(Route.Thread(threadId))
                    } else {
                        Toast.makeText(context, R.string.assistant_email_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    val markdown = rememberMarkdownStyle(remember(context, openCitation) { AssistantUriHandler(context, openCitation) })
    val actions =
        remember(vm, navigator, context, clipboard, scope, markdown, openCitation) {
            ChatActions(
                markdown = markdown,
                onOpenThread = { navigator.push(Route.Thread(it)) },
                onCitation = openCitation,
                known = vm::knownCitedMessage,
                lookup = vm::citedMessage,
                onCopy = { text ->
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text)))
                        Toast.makeText(context, CoreR.string.common_copied, Toast.LENGTH_SHORT).show()
                    }
                },
                onShare = context::shareText,
                onRetry = vm::retry,
                onOpenOutbox = { navigator.push(Route.Outbox) },
            )
        }

    state.actionError?.let { error ->
        val text = error.userMessage()
        LaunchedEffect(error) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            vm.dismissActionError()
        }
    }
    val pop = rememberPop()
    LaunchedEffect(state.deleted) { if (state.deleted) pop() }
    // Back in front (from the background or another screen): pick up questions asked on the web meanwhile.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.refresh() } }
    var dialog by remember { mutableStateOf<DialogKind?>(null) }
    var dialogShown by remember { mutableStateOf(false) }
    val showDialog: (DialogKind) -> Unit = { kind ->
        dialog = kind
        dialogShown = true
    }

    val choices = state.choices
    val resolved = state.resolved
    val hasModelMenu = choices != null && resolved != null && choices.hasEffortChoice
    val hasMenu = state.conversationId != null
    PageScaffold(
        title = state.title ?: stringResource(R.string.assistant_new_chat),
        subtitle = modelSubtitle(choices, resolved),
        onBack = pop,
        largeTitle = false,
        style = PageStyle.Plain,
        actions = {
            if (choices != null && resolved != null && hasModelMenu) {
                ModelMenu(choices, resolved, onModel = vm::selectModel, onEffort = vm::selectEffort)
            }
            if (hasMenu) {
                ChatMenu(onRename = { showDialog(DialogKind.Rename) }, onDelete = { showDialog(DialogKind.Delete) })
            }
        },
        bottomBar = {
            OneFrameLater {
                ChatInputBar(
                    streaming = state.streaming,
                    enabled = state.canSend,
                    context = state.context,
                    onSend = vm::send,
                    onStop = vm::stop,
                    onRemoveContext = vm::removeContext,
                )
            }
        },
    ) { padding ->
        ChatContent(chat, actions, padding, onReload = vm::reload, onAsk = { vm.send(it) })
    }

    val kind = dialog
    if (kind != null) {
        when (kind) {
            DialogKind.Rename ->
                RenameDialog(
                    show = dialogShown,
                    current = state.title.orEmpty(),
                    onConfirm = vm::rename,
                    onDismiss = { dialogShown = false },
                )

            DialogKind.Delete ->
                DeleteDialog(
                    show = dialogShown,
                    title = state.title.orEmpty(),
                    onConfirm = vm::delete,
                    onDismiss = { dialogShown = false },
                )
        }
    }
}

/**
 * [content] in the frame after the page's first one, in which a page that slides in is still outside the screen: bars and
 * input together take longer than a frame. A page that comes back has it at once.
 */
@Composable
internal fun OneFrameLater(content: @Composable () -> Unit) {
    var ready by rememberSaveable { mutableStateOf(false) }
    if (ready) {
        content()
    } else {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            ready = true
        }
    }
}

/** The messages, or what stands in for them. The only part of the page that is composed while an answer is written. */
@Composable
private fun ChatContent(
    chat: State<ChatUiState>,
    actions: ChatActions,
    padding: PaddingValues,
    onReload: () -> Unit,
    onAsk: (String) -> Unit,
) {
    val state = chat.value
    val error = state.historyError
    when {
        state.messages.isNotEmpty() -> MessageList(state.messages, actions, padding)
        error != null -> ErrorState(error.userMessage(), onRetry = onReload, modifier = Modifier.padding(padding))
        state.loadingHistory -> LoadingState(Modifier.padding(padding))
        else -> Suggestions(withContext = state.context != null, padding = padding, onPick = onAsk)
    }
}

/** Empty new chat: a few one-tap questions (labels only), like the web's welcome cards. */
@Composable
private fun Suggestions(withContext: Boolean, padding: PaddingValues, onPick: (String) -> Unit) {
    val items =
        listOf(
            Suggestion(DamailIcons.Receipt, R.string.assistant_suggest_bills, R.string.assistant_suggest_bills_prompt),
            Suggestion(DamailIcons.Reply, R.string.assistant_suggest_reply, R.string.assistant_suggest_reply_prompt),
            Suggestion(DamailIcons.Report, R.string.assistant_suggest_digest, R.string.assistant_suggest_digest_prompt),
            if (withContext) {
                Suggestion(DamailIcons.Pencil, R.string.assistant_suggest_draft_this, R.string.assistant_suggest_draft_this_prompt)
            } else {
                Suggestion(DamailIcons.Pencil, R.string.assistant_suggest_draft, R.string.assistant_suggest_draft_prompt)
            },
        )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        CompositionLocalProvider(LocalGroupColor provides blockColor()) {
            GroupCard {
                items.forEachIndexed { index, item ->
                    val prompt = stringResource(item.prompt)
                    GroupRow(
                        title = stringResource(item.title),
                        icon = item.icon,
                        divider = index < items.lastIndex,
                        onClick = { onPick(prompt) },
                    )
                }
            }
        }
    }
}

private class Suggestion(val icon: ImageVector, @param:StringRes val title: Int, @param:StringRes val prompt: Int)

/**
 * Background of a block set into the white chat page (code, tables, suggestions): the card color, or the grouped page's
 * grey where cards are as white as the page (the light default palette).
 */
@Composable
internal fun blockColor(): Color {
    val colors = MiuixTheme.colorScheme
    return if (colors.surfaceContainer == colors.background) colors.surface else colors.surfaceContainer
}

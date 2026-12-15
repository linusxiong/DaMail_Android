package app.damail.android.feature.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.Address
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.MailThread
import app.damail.android.core.model.MailView
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.Risk
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.glass.GlassAction
import app.damail.android.core.ui.component.glass.GlassActionBar
import app.damail.android.core.ui.component.glass.GlassActionBarDefaults
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.MailtoLink
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.reader.data.attachmentRepository
import app.damail.android.feature.reader.data.readerRepository
import app.damail.android.feature.reader.html.HtmlPreparer
import app.damail.android.feature.reader.security.LinkRisk
import app.damail.android.feature.reader.security.LinkWarning
import app.damail.android.feature.reader.share.ShareFiles
import app.damail.android.feature.reader.ui.AddressSheet
import app.damail.android.feature.reader.ui.ConfirmDialog
import app.damail.android.feature.reader.ui.FolderSheet
import app.damail.android.feature.reader.ui.FollowUpSheet
import app.damail.android.feature.reader.ui.LabelSheet
import app.damail.android.feature.reader.ui.MessageItem
import app.damail.android.feature.reader.ui.RemoteImagesDialog
import app.damail.android.feature.reader.ui.RiskyLinkDialog
import app.damail.android.feature.reader.ui.ScreenActions
import app.damail.android.feature.reader.ui.menuItem
import app.damail.android.feature.reader.ui.rememberCopier
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import app.damail.android.core.ui.R as UiR

private val Starred = Color(0xFFFAAD14)

/** Dialogs and sheets the thread screen can show; at most one at a time. */
private sealed interface Overlay {
    data class RiskyLink(val warning: LinkWarning) : Overlay

    data class RemoteImages(val messageId: Long) : Overlay

    data class Unsubscribe(val message: MessageDetail) : Overlay

    /** [message] null: the whole conversation. */
    data class Purge(val message: MessageDetail?) : Overlay

    data class Folders(val message: MessageDetail?) : Overlay

    data class Labels(val messageId: Long) : Overlay

    data class Contact(val address: Address) : Overlay

    data class FollowUp(val message: MessageDetail) : Overlay
}

/**
 * The conversation: every message as a row that expands in place. The page is one scrolling column
 * (not a lazy list) on purpose: a thread has few messages, and a WebView must keep its state and
 * measured height while it is off screen — a lazy list would destroy and re-create it while scrolling.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ThreadScreen(route: Route.Thread) {
    val vm =
        graphViewModel(key = "thread:${route.threadId}:${route.focusMessageId}") { graph ->
            ThreadViewModel(
                repo = graph.readerRepository(),
                files = graph.attachmentRepository(),
                liveEvents = graph.liveEvents.events,
                autoLoadImages = graph.settingsStore.settings.map { it.loadRemoteImages }.distinctUntilChanged(),
                threadId = route.threadId,
                focusMessageId = route.focusMessageId,
            )
        }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val pop = rememberPop()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    val copiedText = stringResource(UiR.string.common_copied)
    val copy = rememberCopier { scope.launch { snackbar.showSnackbar(copiedText) } }
    val noApp = stringResource(R.string.reader_no_app)
    val chooserOpen = stringResource(R.string.reader_open_with)
    val chooserShare = stringResource(R.string.reader_share_via)

    val actions =
        remember(navigator, context, copy) {
            ScreenActions(
                openLink = { message, url ->
                    handleLink(message, url, navigator::push, { overlay = Overlay.RiskyLink(it) }, context::openUrl)
                },
                compose = { mode, id -> navigator.push(Route.Compose(mode = mode, sourceMessageId = id)) },
                requestImages = { message ->
                    if (message.security?.verdict ==
                        Risk.Dangerous
                    ) {
                        overlay = Overlay.RemoteImages(message.id)
                    } else {
                        vm.allowImages(message.id)
                    }
                },
                showSource = { navigator.push(Route.MessageSource(it)) },
                pickFolder = { overlay = Overlay.Folders(it) },
                editLabels = { overlay = Overlay.Labels(it.id) },
                showAddress = { overlay = Overlay.Contact(it) },
                confirmUnsubscribe = { overlay = Overlay.Unsubscribe(it) },
                pickFollowUp = { overlay = Overlay.FollowUp(it) },
                confirmPurge = { overlay = Overlay.Purge(it) },
                copy = copy,
            )
        }

    val notice = state.notice
    val noticeText = notice?.text()
    LaunchedEffect(notice?.seq) {
        if (notice != null && noticeText != null) {
            vm.consumeNotice(notice.seq)
            snackbar.showSnackbar(noticeText)
        }
    }
    val fileAction = state.fileAction
    LaunchedEffect(fileAction?.seq) {
        if (fileAction != null) {
            val mime = ShareFiles.mimeType(fileAction.file.name, fileAction.declaredType)
            val ok =
                if (fileAction.share) {
                    ShareFiles.share(context, fileAction.file, mime, chooserShare)
                } else {
                    ShareFiles.open(context, fileAction.file, mime, chooserOpen)
                }
            vm.consumeFileAction(fileAction.seq)
            if (!ok) snackbar.showSnackbar(noApp)
        }
    }
    LaunchedEffect(state.leave) { if (state.leave) pop() }

    PageScaffold(
        title = "",
        onBack = pop,
        largeTitle = false,
        // The mail WebView must never be drawn into the blur recording: hwui crashes natively.
        blurBar = false,
        actions = { TopActions(state, vm, navigator::push, route.threadId) { overlay = it } },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            val thread = state.thread
            // The floating Reply / Forward bar acts on one message; the reply space below the last one keeps it clear.
            val target = thread?.let { replyTarget(it.messages, state.expanded, route.focusMessageId) }
            val barSpace = if (target != null) GlassActionBarDefaults.Occupied else 0.dp
            when {
                thread != null -> {
                    val focus = remember { BringIntoViewRequester() }
                    LaunchedEffect(route.focusMessageId, thread.messages.isNotEmpty()) {
                        if (route.focusMessageId != null) {
                            try {
                                focus.bringIntoView()
                            } catch (_: IllegalStateException) {
                                // The focused message is not in the thread (anymore).
                            }
                        }
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Column(Modifier.padding(padding)) {
                            Heading(thread)
                            thread.messages.forEach { message ->
                                key(message.id) {
                                    MessageItem(
                                        message = message,
                                        expanded = message.id in state.expanded,
                                        imagesAllowed = state.loadsRemoteImages(message),
                                        showOriginal = message.id in state.showOriginal,
                                        translating = message.id in state.translating,
                                        translateCooldown = state.translateCooldown,
                                        reanalyzing = message.id in state.reanalyzing,
                                        downloading = state.downloading,
                                        vm = vm,
                                        screen = actions,
                                        modifier = if (message.id ==
                                            route.focusMessageId
                                        ) {
                                            Modifier.bringIntoViewRequester(focus)
                                        } else {
                                            Modifier
                                        },
                                    )
                                }
                            }
                            Spacer(Modifier.height(barSpace))
                        }
                    }
                }

                state.loading -> LoadingState(Modifier.padding(padding))

                state.notFound -> EmptyState(stringResource(R.string.reader_not_found), Modifier.padding(padding))

                else -> ErrorState(state.error?.userMessage().orEmpty(), onRetry = { vm.refresh() }, modifier = Modifier.padding(padding))
            }
            if (target != null) {
                GlassActionBar(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding() + GlassActionBarDefaults.Gap),
                ) {
                    GlassAction(DamailIcons.Reply, stringResource(R.string.reader_reply), { actions.compose(ComposeMode.Reply, target.id) })
                    if (target.to.size + target.cc.size > 1) {
                        GlassAction(
                            DamailIcons.ReplyAll,
                            stringResource(R.string.reader_reply_all),
                            { actions.compose(ComposeMode.ReplyAll, target.id) },
                        )
                    }
                    GlassAction(DamailIcons.Forward, stringResource(R.string.reader_forward), {
                        actions.compose(ComposeMode.Forward, target.id)
                    })
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding() + barSpace))
            // Inside the scaffold content: miuix overlays render in the nearest Scaffold's popup host;
            // outside it (as a sibling) dialogs silently never appear (docs/mistakes.md).
            Overlays(overlay, { overlay = it }, state, vm, navigator::push, context::openUrl, copy)
        }
    }
}

/**
 * The message the floating Reply / Reply all / Forward bar acts on: the focused message if it is open, else the newest
 * open one, else the newest. (Any other message has the same three in its own menu.)
 */
internal fun replyTarget(messages: List<MessageDetail>, expanded: Set<Long>, focusId: Long?): MessageDetail? =
    messages.firstOrNull { it.id == focusId && it.id in expanded } ?: messages.lastOrNull { it.id in expanded } ?: messages.lastOrNull()

/** The subject: 17 sp, at most three lines until tapped, with the message count underneath rather than squeezing it. */
@Composable
private fun Heading(thread: MailThread) {
    var open by rememberSaveable(thread.threadId) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SelectionContainer {
            Text(
                thread.subject.ifBlank { stringResource(R.string.reader_no_subject) },
                fontSize = 17.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (open) Int.MAX_VALUE else SUBJECT_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { open = !open },
            )
        }
        if (thread.messages.size > 1) {
            Text(
                pluralStringResource(R.plurals.reader_message_count, thread.messages.size, thread.messages.size),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

private const val SUBJECT_LINES = 3

@Composable
private fun Notice.text(): String = when {
    error != null -> {
        val message = error.userMessage()
        res?.let { stringResource(it, message) } ?: message
    }

    text != null -> text

    res != null -> stringResource(res, *args.toTypedArray())

    else -> ""
}

/** Routes a tapped link: mailto opens the composer, http(s) opens a Custom Tab, risky ones ask first, the rest is ignored. */
private fun handleLink(message: MessageDetail, url: String, push: (Route) -> Unit, ask: (LinkWarning) -> Unit, open: (String) -> Unit) {
    when (url.substringBefore(':').lowercase()) {
        // Same RFC 6068 parsing as links from other apps: recipients, cc, bcc, subject and body.
        "mailto" -> MailtoLink.parse(url)?.let(push)

        "http", "https" -> {
            val parsed = LinkRisk.parseHttp(url) ?: return
            if (parsed.host == HtmlPreparer.INLINE_HOST) return
            val warning = LinkRisk.check(url, message.security)
            if (warning != null) ask(warning) else open(parsed.toString())
        }

        else -> Unit
    }
}

@Composable
private fun RowScope.TopActions(
    state: ThreadUiState,
    vm: ThreadViewModel,
    push: (Route) -> Unit,
    threadId: String,
    show: (Overlay) -> Unit,
) {
    val thread = state.thread ?: return
    val messages = thread.messages
    val starred = messages.any { it.flagged }
    val hasInbox = messages.any { it.inInbox }
    val allTrashed = messages.isNotEmpty() && messages.all { it.inTrash }
    val inJunk = messages.any { it.inJunk }
    val last = messages.lastOrNull()
    val enabled = !state.working
    IconButton(onClick = vm::toggleStar, enabled = enabled) {
        Icon(
            if (starred) DamailIcons.StarFilled else DamailIcons.Star,
            contentDescription = stringResource(if (starred) R.string.reader_unstar else R.string.reader_star),
            tint = if (starred) Starred else MiuixTheme.colorScheme.onSurface,
        )
    }
    if (hasInbox) {
        IconButton(onClick = vm::archive, enabled = enabled) {
            Icon(DamailIcons.Archive, contentDescription = stringResource(R.string.reader_archive))
        }
    }
    IconButton(onClick = { if (allTrashed) show(Overlay.Purge(null)) else vm.trash() }, enabled = enabled) {
        Icon(
            DamailIcons.Delete,
            contentDescription = stringResource(if (allTrashed) R.string.reader_delete_forever else R.string.reader_delete),
        )
    }
    val labels =
        listOf(
            stringResource(R.string.reader_mark_unread),
            stringResource(R.string.reader_move_to),
            stringResource(if (inJunk) R.string.reader_not_junk else R.string.reader_junk),
            stringResource(R.string.reader_expand_all),
            stringResource(R.string.reader_collapse_all),
            stringResource(R.string.reader_ask_ai),
            stringResource(R.string.reader_view_source),
            stringResource(UiR.string.common_refresh),
        )
    val entries =
        listOf(
            DropdownEntry(
                listOf(
                    menuItem(labels[0], DamailIcons.MarkUnread, enabled) { vm.markUnread() },
                    menuItem(labels[1], DamailIcons.Folder, enabled) { show(Overlay.Folders(null)) },
                    menuItem(labels[2], if (inJunk) DamailIcons.MoveToInbox else DamailIcons.Junk, enabled) {
                        if (inJunk) vm.notJunk() else vm.junk()
                    },
                ),
            ),
            DropdownEntry(
                buildList {
                    if (messages.size > 1) {
                        add(menuItem(labels[3], DamailIcons.ExpandMore) { vm.setAllExpanded(true) })
                        add(menuItem(labels[4], DamailIcons.ExpandLess) { vm.setAllExpanded(false) })
                    }
                    add(menuItem(labels[5], DamailIcons.Chat) { push(Route.AssistantChat(contextThreadId = threadId)) })
                    last?.let { add(menuItem(labels[6], DamailIcons.Code) { push(Route.MessageSource(it.id)) }) }
                    add(menuItem(labels[7], DamailIcons.Refresh) { vm.refresh() })
                },
            ),
        )
    OverlayIconDropdownMenu(entries = entries, collapseOnSelection = true) {
        Icon(DamailIcons.More, contentDescription = stringResource(UiR.string.common_more))
    }
}

@Composable
private fun Overlays(
    overlay: Overlay?,
    set: (Overlay?) -> Unit,
    state: ThreadUiState,
    vm: ThreadViewModel,
    push: (Route) -> Unit,
    open: (String) -> Unit,
    copy: (String, Boolean) -> Unit,
) {
    val dismiss = { set(null) }
    when (overlay) {
        null -> Unit

        is Overlay.RiskyLink -> RiskyLinkDialog(overlay.warning, onOpen = {
            open(overlay.warning.href)
            dismiss()
        }, onDismiss = dismiss)

        is Overlay.RemoteImages -> RemoteImagesDialog(onConfirm = {
            vm.allowImages(overlay.messageId)
            dismiss()
        }, onDismiss = dismiss)

        is Overlay.Unsubscribe -> UnsubscribeDialog(overlay.message, onConfirm = {
            val url = overlay.message.unsubscribe?.url
            if (overlay.message.unsubscribe?.method == "link" && url != null && LinkRisk.parseHttp(url) != null) open(url)
            vm.unsubscribe(overlay.message.id)
            dismiss()
        }, onDismiss = dismiss)

        is Overlay.Purge -> {
            val count = if (overlay.message == null) state.thread?.messages?.size ?: 1 else 1
            ConfirmDialog(
                title = pluralStringResource(R.plurals.reader_purge, count, count),
                confirmText = stringResource(R.string.reader_delete_forever),
                danger = true,
                onConfirm = {
                    overlay.message?.let { vm.purgeMessage(it.id) } ?: vm.purge()
                    dismiss()
                },
                onDismiss = dismiss,
            )
        }

        is Overlay.Folders -> {
            val accountId = overlay.message?.accountId ?: state.thread?.messages?.lastOrNull()?.accountId
            LaunchedEffect(accountId) { accountId?.let(vm::loadFolders) }
            val folders = accountId?.let { state.folders[it] }?.let { list ->
                overlay.message?.let { m -> list.filter { it.path != m.folder } }
                    ?: list
            }
            FolderSheet(
                folders = folders,
                onPick = { folder ->
                    overlay.message?.let { vm.moveMessage(it.id, folder) } ?: vm.moveTo(folder)
                    dismiss()
                },
                onDismiss = dismiss,
            )
        }

        is Overlay.Labels -> {
            LaunchedEffect(Unit) { vm.loadLabels() }
            val selected = state.thread?.messages?.firstOrNull { it.id == overlay.messageId }?.labels?.mapTo(HashSet()) { it.id }.orEmpty()
            LabelSheet(state.labels, selected, onToggle = { label, add -> vm.setLabel(overlay.messageId, label, add) }, onDismiss = dismiss)
        }

        is Overlay.FollowUp -> FollowUpSheet(
            current = remember(overlay.message.followUp?.dueAt) {
                overlay.message.followUp?.dueAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
            },
            now = remember { Instant.now() },
            onPick = {
                vm.remindAt(overlay.message.id, it)
                dismiss()
            },
            onDismiss = dismiss,
        )

        is Overlay.Contact -> {
            val address = overlay.address.address.orEmpty()
            AddressSheet(
                address = overlay.address,
                onCopy = {
                    copy(address, false)
                    dismiss()
                },
                onFrom = {
                    push(Route.Search(MailFilter(view = MailView.All, query = "from:$address")))
                    dismiss()
                },
                onTo = {
                    push(Route.Search(MailFilter(view = MailView.All, query = "to:$address")))
                    dismiss()
                },
                onWrite = {
                    push(Route.Compose(to = address))
                    dismiss()
                },
                onDismiss = dismiss,
            )
        }
    }
}

@Composable
private fun UnsubscribeDialog(message: MessageDetail, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val info = message.unsubscribe ?: return
    val sender = message.from.name?.takeIf { it.isNotBlank() } ?: message.from.address ?: stringResource(R.string.reader_unknown_sender)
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
        title = stringResource(R.string.reader_unsub_title, sender),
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

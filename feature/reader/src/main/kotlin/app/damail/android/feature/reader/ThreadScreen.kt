package app.damail.android.feature.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.MailView
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.model.Risk
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.EmptyState
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassGroup
import app.damail.android.core.ui.component.glass.GlassGroupIcon
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.MailtoLink
import app.damail.android.core.ui.navigation.Navigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.LocalPageColor
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.reader.data.attachmentRepository
import app.damail.android.feature.reader.data.readerRepository
import app.damail.android.feature.reader.html.HtmlPreparer
import app.damail.android.feature.reader.security.LinkRisk
import app.damail.android.feature.reader.security.LinkWarning
import app.damail.android.feature.reader.share.ShareFiles
import app.damail.android.feature.reader.ui.MessageItem
import app.damail.android.feature.reader.ui.MessagePanel
import app.damail.android.feature.reader.ui.OverlayState
import app.damail.android.feature.reader.ui.PanelAction
import app.damail.android.feature.reader.ui.PanelContext
import app.damail.android.feature.reader.ui.ScreenActions
import app.damail.android.feature.reader.ui.SubjectLine
import app.damail.android.feature.reader.ui.rememberCopier
import app.damail.android.feature.reader.ui.softFill
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import kotlin.math.roundToInt
import app.damail.android.core.ui.R as UiR

/**
 * The conversation, laid out like Apple's Mail (ADR 0028): messages edge to edge with a grey band between them, previous
 * and next at the top, delete / archive / move / reply and a new mail at the bottom, everything else in the panel behind
 * reply. The page is one scrolling column (not a lazy list) on purpose: a thread has few messages, and a WebView must
 * keep its state and measured height while it is off screen — a lazy list would destroy and re-create it while scrolling.
 *
 * [depth]: where the page is in a page transition, from -1 (still outside) to 0 (here); more is below another page.
 */
@Composable
fun ThreadScreen(route: Route.Thread, depth: () -> Float = { 0f }) {
    val vm =
        graphViewModel(key = "thread:${route.threadId}:${route.focusMessageId}") { graph ->
            ThreadViewModel(
                repo = graph.readerRepository(),
                files = graph.attachmentRepository(),
                liveEvents = graph.liveEvents.events,
                autoLoadImages = graph.settingsStore.settings.map { it.loadRemoteImages }.distinctUntilChanged(),
                threadId = route.threadId,
                focusMessageId = route.focusMessageId,
                summaries = graph.settingsStore.settings.map { it.mailSummaries }.distinctUntilChanged(),
            )
        }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val overlay = remember { OverlayState<Overlay>() }
    val question = rememberSaveable(saver = QuestionSaver) { OverlayState<Question>() }
    val panel = remember { OverlayState<MessageDetail>() }
    val copiedText = stringResource(UiR.string.common_copied)
    val copy = rememberCopier { scope.launch { snackbar.showSnackbar(copiedText) } }

    val settings = LocalAppGraph.current.settingsStore

    val actions =
        remember(navigator, context, copy, settings, question) {
            ScreenActions(
                openLink = { message, url ->
                    handleLink(message, url, navigator::push, { question.show(Question.RiskyLink(it)) }, context::openUrl)
                },
                requestImages = { message ->
                    if (message.security?.verdict == Risk.Dangerous) {
                        question.show(Question.RemoteImages(message.id))
                    } else {
                        vm.allowImages(message.id)
                    }
                },
                editLabels = { overlay.show(Overlay.Labels(it)) },
                showAddress = { overlay.show(Overlay.Contact(it)) },
                showPanel = { panel.show(it) },
                copy = copy,
                showSummaries = { scope.launch { settings.setMailSummaries(it) } },
            )
        }

    Notices(state, vm, snackbar)
    LeaveWhenDone(state.leave, route, navigator)

    val thread = state.thread
    val messages = thread?.messages.orEmpty()
    // Reply and its panel act on one message.
    val target = replyTarget(messages, state.expanded, route.focusMessageId)
    PrefetchNext(thread != null, route.threadId, navigator, vm)
    PageScaffold(
        title = "",
        subtitle = if (messages.size > 1) pluralStringResource(R.plurals.reader_message_count, messages.size, messages.size) else "",
        onBack = rememberPop(),
        largeTitle = false,
        style = PageStyle.Plain,
        // The mail WebView must never be drawn into the blur recording: hwui crashes natively.
        blurBar = false,
        actions = { StepButtons(route.threadId, navigator) },
        bottomToolbar =
        if (target == null && !state.loading) {
            null
        } else {
            {
                // There from the start, also while the conversation is loading: stepping to the next one must not blink it.
                ThreadToolbar(
                    messages = messages,
                    enabled = !state.working,
                    onDelete = { question.remove(vm, if (messages.isGone()) Removal.Kind.Purge else Removal.Kind.Trash, null) },
                    onArchive = vm::archive,
                    onMove = { if (target != null) overlay.show(Overlay.Folders(null)) },
                    onReply = { target?.let(panel::show) },
                    onCompose = { navigator.push(Route.Compose()) },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            when {
                thread != null -> Arriving(route.threadId, depth) { arrived ->
                    Conversation(state, route.focusMessageId, padding, vm, actions, arrived)
                }

                state.loading -> LoadingSoon(Modifier.padding(padding))

                state.notFound -> EmptyState(stringResource(R.string.reader_not_found), Modifier.padding(padding))

                else -> ErrorState(state.error?.userMessage().orEmpty(), onRetry = { vm.refresh() }, modifier = Modifier.padding(padding))
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding()))
            // Inside the scaffold content: miuix overlays render in the nearest Scaffold's popup host;
            // outside it (as a sibling) dialogs silently never appear (docs/mistakes.md).
            ThreadPanel(panel, state, onAction = { message, action ->
                perform(action, message, route.threadId, vm, navigator, overlay, question)
            })
            ThreadOverlays(overlay, state, vm, question, navigator::push, copy)
            ThreadQuestions(question, state, vm, context::openUrl)
        }
    }
}

/**
 * The message the reply button and its panel act on: the focused message if it is open, else the newest open one, else
 * the newest. (Any other message has the same panel behind its own ⋯.)
 */
internal fun replyTarget(messages: List<MessageDetail>, expanded: Set<Long>, focusId: Long?): MessageDetail? =
    messages.firstOrNull { it.id == focusId && it.id in expanded } ?: messages.lastOrNull { it.id in expanded } ?: messages.lastOrNull()

// ---- bars ----

/** Previous / next conversation of the list this one was opened from; nothing when it was opened from elsewhere. */
@Composable
private fun RowScope.StepButtons(threadId: String, navigator: Navigator) {
    val neighbours = neighboursOf(navigator.threadOrder, threadId) ?: return
    fun step(to: String?, direction: Int) {
        if (to == null) return
        ThreadStep.begin(to, direction)
        navigator.replace(Route.Thread(to))
    }
    GlassGroupIcon(
        DamailIcons.ChevronUp,
        stringResource(R.string.reader_previous),
        onClick = { step(neighbours.previous, -1) },
        enabled = neighbours.previous != null,
    )
    GlassGroupIcon(
        DamailIcons.ChevronDown,
        stringResource(R.string.reader_next),
        onClick = { step(neighbours.next, 1) },
        enabled = neighbours.next != null,
    )
}

/** Everything is in Trash already, so deleting is for good. */
private fun List<MessageDetail>.isGone() = isNotEmpty() && all { it.inTrash }

/**
 * Delete, archive, move (the whole conversation) and reply in one capsule; a new mail on its own at the right. No
 * [messages] yet: as for a mail in the inbox, which most are.
 */
@Composable
private fun RowScope.ThreadToolbar(
    messages: List<MessageDetail>,
    enabled: Boolean,
    onDelete: () -> Unit,
    onArchive: () -> Unit,
    onMove: () -> Unit,
    onReply: () -> Unit,
    onCompose: () -> Unit,
) {
    val slot = Modifier.size(ToolbarSlot, GlassDefaults.ToolbarButton)
    val gone = messages.isGone()
    GlassGroup(height = GlassDefaults.ToolbarButton) {
        GlassGroupIcon(
            DamailIcons.Delete,
            stringResource(if (gone) R.string.reader_delete_forever else R.string.reader_delete),
            onDelete,
            slot,
            enabled,
        )
        if (messages.isEmpty() || messages.any { it.inInbox }) {
            GlassGroupIcon(DamailIcons.Archive, stringResource(R.string.reader_archive), onArchive, slot, enabled)
        }
        GlassGroupIcon(DamailIcons.Folder, stringResource(R.string.reader_move_to), onMove, slot, enabled)
        GlassGroupIcon(DamailIcons.Reply, stringResource(R.string.reader_reply), onReply, slot)
    }
    Spacer(Modifier.weight(1f))
    GlassIconButton(DamailIcons.Edit, stringResource(R.string.reader_new_mail), onCompose, size = GlassDefaults.ToolbarButton)
}

/** Four of these, the compose button and the margins still fit a 320 dp wide window. */
private val ToolbarSlot = 54.dp

// ---- content ----

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Conversation(
    state: ThreadUiState,
    focusMessageId: Long?,
    padding: PaddingValues,
    vm: ThreadViewModel,
    actions: ScreenActions,
    arrived: () -> Boolean,
) {
    val thread = state.thread ?: return
    val focus = remember { BringIntoViewRequester() }
    val barHeight = with(LocalDensity.current) { padding.calculateTopPadding().toPx() }
    LaunchedEffect(focusMessageId, thread.messages.isNotEmpty()) {
        if (focusMessageId != null) {
            try {
                // The page scrolls beneath the top bar: ask for the bar's height above the message as well.
                focus.bringIntoView(Rect(0f, -barHeight, 1f, barHeight))
            } catch (_: IllegalStateException) {
                // The focused message is not in the thread (anymore).
            }
        }
    }
    val several = thread.messages.size > 1
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
        if (several) SubjectLine(thread.subject, thread.threadId, Modifier.padding(top = 4.dp, bottom = 8.dp))
        thread.messages.forEachIndexed { index, message ->
            key(message.id) {
                if (index > 0) Spacer(Modifier.fillMaxWidth().height(8.dp).background(softFill()))
                MessageItem(
                    message = message,
                    // A single message has nothing to fold away for.
                    expanded = !several || message.id in state.expanded,
                    foldable = several,
                    subject = if (several) null else thread.subject,
                    imagesAllowed = state.loadsRemoteImages(message),
                    showOriginal = message.id in state.showOriginal,
                    translating = message.id in state.translating,
                    summarizing = message.id in state.reanalyzing,
                    showSummary = state.showSummaries,
                    downloading = state.downloading,
                    vm = vm,
                    screen = actions,
                    arrived = arrived,
                    modifier = if (message.id == focusMessageId) Modifier.bringIntoViewRequester(focus) else Modifier,
                )
            }
        }
    }
}

/**
 * How a conversation arrives from the previous / next buttons: it slides in a little from the side it lies on while the
 * page color over it clears. The veil is drawn **on top**: the content holds a WebView, which must not be drawn into a
 * translucent layer. Opened in any other way the page transition is enough and this does nothing.
 *
 * [content] is told once the page has arrived, by whichever of the two: as good as, both end so slowly that a frame
 * missed there moves nothing anymore.
 */
@Composable
internal fun Arriving(threadId: String, depth: () -> Float, content: @Composable (arrived: () -> Boolean) -> Unit) {
    val direction = remember { ThreadStep.directionFor(threadId) }
    val progress = remember { Animatable(if (direction == 0) 1f else 0f) }
    LaunchedEffect(Unit) {
        ThreadStep.end(threadId)
        progress.animateTo(1f, spring(stiffness = ARRIVAL_STIFFNESS))
    }
    val isHere = { progress.value > 1f - AS_GOOD_AS && depth() > -AS_GOOD_AS }
    // Stays so: going back moves the page again, with everything on it.
    var arrived by remember { mutableStateOf(Snapshot.withoutReadObservation(isHere)) }
    LaunchedEffect(Unit) {
        if (!arrived) snapshotFlow(isHere).first { it }
        arrived = true
    }
    val pageColor = LocalPageColor.current
    Box(
        Modifier.fillMaxSize().offset {
            IntOffset(0, (direction * (1f - progress.value) * ArrivalSlide.toPx()).roundToInt())
        },
    ) { content { arrived } }
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val veil = 1f - progress.value
            if (veil > 0f) drawRect(pageColor, alpha = veil.coerceAtMost(1f))
        },
    )
}

private val ArrivalSlide = 56.dp
private const val ARRIVAL_STIFFNESS = 380f

/**
 * What may be missing of the way, as a share of it. Both animations take their last 200 ms for it and move a dozen pixels
 * a frame by then: the frame that the WebView costs does not show, and the body is there when the page comes to rest.
 */
private const val AS_GOOD_AS = 0.05f

/** The spinner only when loading takes noticeably long: most conversations come from the cache or arrive at once. */
@Composable
private fun LoadingSoon(modifier: Modifier) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LOADING_DELAY_MILLIS)
        late = true
    }
    if (late) LoadingState(modifier)
}

private const val LOADING_DELAY_MILLIS = 400L

// ---- effects ----

/** Once this conversation is there, the one the reader is likely to step to is fetched ahead; the way it came is the way on. */
@Composable
private fun PrefetchNext(loaded: Boolean, threadId: String, navigator: Navigator, vm: ThreadViewModel) {
    val backwards = remember { ThreadStep.directionFor(threadId) < 0 }
    val neighbours = neighboursOf(navigator.threadOrder, threadId)
    val ahead = if (backwards) neighbours?.previous else neighbours?.next
    LaunchedEffect(loaded, ahead) { if (loaded && ahead != null) vm.prefetch(ahead) }
}

@Composable
private fun Notices(state: ThreadUiState, vm: ThreadViewModel, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val noApp = stringResource(R.string.reader_no_app)
    val chooserOpen = stringResource(R.string.reader_open_with)
    val chooserShare = stringResource(R.string.reader_share_via)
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
}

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

/**
 * The conversation was archived, deleted or moved: on to the next one of the list it came from, or back when there is
 * none. Only while this page is on top; another page opened meanwhile stays, and this one goes when it is reached again.
 */
@Composable
private fun LeaveWhenDone(leave: Boolean, route: Route.Thread, navigator: Navigator) {
    val onTop = navigator.current() == route
    LaunchedEffect(leave, onTop) {
        if (!leave || !onTop) return@LaunchedEffect
        val next = neighboursOf(navigator.threadOrder, route.threadId)?.next
        navigator.threadOrder -= route.threadId
        if (next == null) {
            navigator.pop()
        } else {
            ThreadStep.begin(next, 1)
            navigator.replace(Route.Thread(next))
        }
    }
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

// ---- panel ----

/** The action panel for the message it was opened for, always with that message's current state. */
@Composable
private fun ThreadPanel(panel: OverlayState<MessageDetail>, state: ThreadUiState, onAction: (MessageDetail, PanelAction) -> Unit) {
    val opened = panel.value ?: return
    val messages = state.thread?.messages.orEmpty()
    val message = messages.firstOrNull { it.id == opened.id } ?: opened
    key(panel.generation) {
        MessagePanel(
            show = panel.visible,
            message = message,
            context =
            PanelContext(
                conversation = messages.size > 1,
                threadInJunk = messages.any { it.inJunk },
                showingTranslation = message.translation != null && message.id !in state.showOriginal,
                translating = message.id in state.translating,
                translateCooldown = state.translateCooldown,
                reanalyzing = message.id in state.reanalyzing,
                working = state.working,
            ),
            onDismiss = panel::dismiss,
            onAction = { onAction(message, it) },
        )
    }
}

private fun perform(
    action: PanelAction,
    message: MessageDetail,
    threadId: String,
    vm: ThreadViewModel,
    navigator: Navigator,
    overlay: OverlayState<Overlay>,
    question: OverlayState<Question>,
) {
    val id = message.id
    fun compose(mode: ComposeMode) = navigator.push(Route.Compose(mode = mode, sourceMessageId = id))
    when (action) {
        PanelAction.Reply -> compose(ComposeMode.Reply)
        PanelAction.ReplyAll -> compose(ComposeMode.ReplyAll)
        PanelAction.Forward -> compose(ComposeMode.Forward)
        PanelAction.Delete -> question.remove(vm, if (message.inTrash) Removal.Kind.Purge else Removal.Kind.Trash, id)
        PanelAction.Remind -> overlay.show(Overlay.FollowUp(message))
        PanelAction.Flag -> vm.setStarred(id, true)
        PanelAction.Unflag -> vm.setStarred(id, false)
        PanelAction.MarkUnread -> vm.setRead(id, false)
        PanelAction.MarkRead -> vm.setRead(id, true)
        PanelAction.Move -> overlay.show(Overlay.Folders(message))
        PanelAction.Archive -> vm.archiveMessage(id)
        PanelAction.Junk -> question.remove(vm, Removal.Kind.Junk, id)
        PanelAction.NotJunk -> vm.notJunkMessage(id)
        PanelAction.JunkThread -> question.remove(vm, Removal.Kind.Junk, null)
        PanelAction.NotJunkThread -> vm.notJunk()
        PanelAction.Translate -> vm.translate(id)
        PanelAction.TranslateAgain -> vm.translate(id, force = true)
        PanelAction.ShowOriginal, PanelAction.ShowTranslation -> vm.toggleOriginal(id)
        PanelAction.Labels -> overlay.show(Overlay.Labels(message))
        PanelAction.Reanalyze -> vm.reanalyze(id)
        PanelAction.DismissNeedsReply -> vm.setReplyDismissed(id, true)
        PanelAction.RestoreNeedsReply -> vm.setReplyDismissed(id, false)
        PanelAction.AskAi -> navigator.push(Route.AssistantChat(contextThreadId = threadId))
        PanelAction.SearchSender -> navigator.push(searchRoute("from", message.from.address.orEmpty()))
        PanelAction.Unsubscribe -> question.show(Question.Unsubscribe(id))
        PanelAction.Source -> navigator.push(Route.MessageSource(id))
        PanelAction.ExpandAll -> vm.setAllExpanded(true)
        PanelAction.CollapseAll -> vm.setAllExpanded(false)
        PanelAction.Refresh -> vm.refresh()
    }
}

internal fun searchRoute(field: String, address: String) = Route.Search(MailFilter(view = MailView.All, query = "$field:$address"))

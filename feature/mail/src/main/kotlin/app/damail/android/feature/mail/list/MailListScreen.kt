package app.damail.android.feature.mail.list

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.ActionMenuGroups
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.component.glass.GlassSearchButton
import app.damail.android.core.ui.component.glass.GlassTextButton
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.ConfirmDialog
import app.damail.android.feature.mail.component.EventToasts
import app.damail.android.feature.mail.component.MoveSheet
import app.damail.android.feature.mail.component.RowCallbacks
import app.damail.android.feature.mail.component.SelectionBar
import app.damail.android.feature.mail.component.SelectionFacts
import app.damail.android.feature.mail.component.ThreadListView
import app.damail.android.feature.mail.component.listMailbox
import app.damail.android.feature.mail.component.listTitle
import app.damail.android.feature.mail.component.rememberRowTexts
import app.damail.android.feature.mail.component.updatedText
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.mailRepository
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/**
 * The part of the state the page around the rows draws. Compared by value: the list itself changes with every page and
 * refresh, also in the middle of a fling, and must not take the bars, the menu and the toolbar along.
 */
private data class ListPage(
    val filter: MailFilter,
    val unreadOnly: Boolean,
    val hasRows: Boolean,
    val selecting: Boolean,
    val selected: Int,
    val allSelected: Boolean,
    val nav: MailNav,
    val context: ListContext,
    val syncing: Boolean,
    val tabs: InboxTabs?,
    val canHaveTabs: Boolean,
)

private fun MailListUiState.page() = ListPage(
    filter = list.filter,
    unreadOnly = list.unreadOnly,
    hasRows = list.items.isNotEmpty(),
    selecting = list.selecting,
    selected = list.selected.size,
    allSelected = list.items.isNotEmpty() && list.selected.size == list.items.size,
    nav = nav,
    context = context,
    syncing = syncing,
    tabs = tabs,
    canHaveTabs = canHaveTabs,
)

/**
 * A list of conversations: an inbox (with its category tabs), a view, folder, category or label. Filter, search and
 * compose float over its bottom edge; "Select" turns the page into multi-select. Layout as in Apple's Mail (ADR 0028).
 */
@Composable
internal fun MailListScreen(initialFilter: MailFilter, bottomInset: Dp, onBack: (() -> Unit)?, vmKey: String?) {
    val vm =
        graphViewModel(key = vmKey) { graph ->
            MailListViewModel(
                graph.mailRepository(),
                graph.liveEvents.events,
                initialFilter,
                inboxTabs = graph.settingsStore.settings.map { s -> s.inboxTabs.takeIf { s.mailCategories } }.distinctUntilChanged(),
                saveCategories = graph.settingsStore::setMailCategories,
            )
        }
    val uiState = vm.state.collectAsStateWithLifecycle()
    val ui by remember(uiState) { derivedStateOf(structuralEqualityPolicy()) { uiState.value.page() } }
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    val selecting = ui.selecting

    var confirmMarkRead by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    // What the folder list is about: it still shows while the sheet closes and the selection is gone.
    var toMove by remember { mutableStateOf(emptyList<ThreadSummary>()) }

    BackHandler(enabled = selecting) { vm.clearSelection() }
    // A list that was left and re-entered, or an app brought back, shows counters from before.
    LifecycleResumeEffect(vm) {
        vm.onResume()
        onPauseOrDispose {}
    }
    EventToasts(vm.events)

    val rowCallbacks =
        remember(vm, navigator, haptics) {
            RowCallbacks(
                onOpen = { thread ->
                    navigator.threadOrder = vm.state.value.list.items.map { it.threadId }
                    navigator.push(Route.Thread(thread.threadId))
                },
                onToggle = vm::toggleSelect,
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.toggleSelect(it)
                },
                onSwipe = { action, id -> vm.act(action, setOf(id)) },
                onMove = { id, folderId -> vm.move(folderId, setOf(id)) },
            )
        }

    val title = listTitle(ui.filter, ui.nav)
    val unread = unreadCount(ui.filter, ui.nav)

    PageScaffold(
        title = if (selecting) pluralStringResource(R.plurals.mail_selected, ui.selected, ui.selected) else title,
        subtitle = listSubtitle(ui, unread),
        onBack = onBack,
        style = PageStyle.Plain,
        bottomInset = bottomInset,
        navigationIcon =
        if (selecting) {
            {
                BarText(stringResource(if (ui.allSelected) R.string.mail_select_none else R.string.mail_select_all)) {
                    if (ui.allSelected) vm.selectNone() else vm.selectAll()
                }
            }
        } else {
            null
        },
        groupActions = false,
        actions = {
            if (selecting) {
                GlassIconButton(DamailIcons.Check, stringResource(UiR.string.common_done), onClick = vm::clearSelection, prominent = true)
            } else {
                GlassTextButton(stringResource(R.string.mail_select), onClick = vm::startSelecting, enabled = ui.hasRows)
                ListMenu(
                    ui,
                    unread,
                    onCategories = vm::showCategories,
                    onEditTabs = { navigator.push(Route.InboxTabs) },
                    onMarkRead = { confirmMarkRead = true },
                    onSync = vm::sync,
                )
            }
        },
        barContent = {
            val tabs = ui.tabs
            if (tabs != null) CategoryTabs(tabs, onSelect = vm::setTab, enabled = !selecting)
        },
        bottomToolbar = {
            if (selecting) {
                val list = uiState.value.list
                val facts = remember(list.items, list.selected) { SelectionFacts(list.items.filter { it.threadId in list.selected }) }
                SelectionBar(
                    facts = facts,
                    context = ui.context,
                    onAction = { action -> if (action == RowAction.Delete) confirmDelete = true else vm.act(action) },
                    onMove = {
                        toMove = list.items.filter { it.threadId in list.selected }
                        moving = true
                    },
                    modifier = Modifier.weight(1f),
                )
            } else {
                ListToolbar(
                    unreadOnly = ui.unreadOnly,
                    canFilter = ui.context.canFilterUnread,
                    onFilter = { vm.setUnreadOnly(!ui.unreadOnly) },
                    onSearch = { navigator.push(Route.Search(ui.filter.copy(title = null))) },
                    onCompose = { navigator.push(Route.Compose()) },
                )
            }
        },
    ) { padding ->
        val state = uiState.value
        ThreadListView(
            state = state.list,
            context = state.context,
            nav = state.nav,
            contentPadding = padding,
            rowCallbacks = rowCallbacks,
            onRefresh = vm::refresh,
            onLoadMore = vm::loadMore,
            onRetry = vm::retry,
            onRetryMore = vm::retryLoadMore,
        )
    }

    MoveSheet(
        show = moving,
        threads = toMove,
        filter = ui.filter,
        nav = ui.nav,
        texts = rememberRowTexts(),
        onMove = { vm.move(it, toMove.mapTo(HashSet()) { t -> t.threadId }) },
        onAction = { vm.act(it, toMove.mapTo(HashSet()) { t -> t.threadId }) },
        onDismiss = { moving = false },
    )
    // The counters say how much an inbox holds, not how much of it is in one tab.
    val part = ui.tabs?.takeUnless { it.selected == TAB_ALL }
    val whole = part == null
    val scope = part?.selectedTitle() ?: title
    ConfirmDialog(
        show = confirmMarkRead,
        title =
        if (whole && unread != null && unread > 0) {
            pluralStringResource(R.plurals.mail_mark_all_read_title_n, unread, unread, scope)
        } else {
            stringResource(R.string.mail_mark_all_read_title, scope)
        },
        confirmText = stringResource(R.string.mail_menu_mark_all_read),
        onConfirm = vm::markAllRead,
        onDismiss = { confirmMarkRead = false },
    )
    ConfirmDialog(
        show = confirmDelete,
        title = pluralStringResource(R.plurals.mail_delete_forever_title, ui.selected, ui.selected),
        confirmText = stringResource(R.string.mail_action_delete_forever),
        destructive = true,
        onConfirm = { vm.act(RowAction.Delete) },
        onDismiss = { confirmDelete = false },
    )
}

/** "Work · Updated just now · 12 unread". */
@Composable
private fun listSubtitle(ui: ListPage, unread: Int?): String = listOfNotNull(
    listMailbox(ui.filter, ui.nav),
    updatedText(ui.nav, ui.syncing, ui.context.syncAccountId).takeIf { it.isNotEmpty() },
    unread?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.mail_unread_n, it, it) },
).joinToString(" · ")

@Composable
private fun ListMenu(
    ui: ListPage,
    unread: Int?,
    onCategories: (Boolean) -> Unit,
    onEditTabs: () -> Unit,
    onMarkRead: () -> Unit,
    onSync: () -> Unit,
) {
    val layout =
        if (ui.canHaveTabs) {
            listOf(
                DropdownItem(stringResource(R.string.mail_menu_categories), selected = ui.tabs != null, onClick = { onCategories(true) }),
                DropdownItem(stringResource(R.string.mail_menu_list_view), selected = ui.tabs == null, onClick = { onCategories(false) }),
            )
        } else {
            emptyList()
        }
    val edit =
        if (ui.canHaveTabs) listOf(DropdownItem(stringResource(R.string.mail_menu_edit_tabs), onClick = onEditTabs)) else emptyList()
    val actions =
        buildList {
            if (canMarkAllRead(ui.filter, ui.nav) && unread != 0) {
                add(DropdownItem(stringResource(R.string.mail_menu_mark_all_read), onClick = onMarkRead))
            }
            if (ui.context.canSync) {
                val all = !ui.context.scopedToSingle && ui.nav.accounts.count { it.enabled } > 1
                val text = stringResource(if (all) R.string.mail_menu_sync_all else R.string.mail_menu_sync)
                add(DropdownItem(text, enabled = !ui.syncing, onClick = onSync))
            }
        }
    if (layout.isEmpty() && actions.isEmpty()) return
    var show by remember { mutableStateOf(false) }
    Box {
        GlassIconButton(DamailIcons.More, stringResource(UiR.string.common_more), onClick = { show = true })
        ActionMenuGroups(show = show, groups = listOf(layout, edit, actions), onDismiss = { show = false })
    }
}

/** Filter, search, compose. With the filter on, the search field makes room for what it is. */
@Composable
private fun RowScope.ListToolbar(
    unreadOnly: Boolean,
    canFilter: Boolean,
    onFilter: () -> Unit,
    onSearch: () -> Unit,
    onCompose: () -> Unit,
) {
    if (canFilter) {
        GlassIconButton(
            DamailIcons.Filter,
            stringResource(R.string.mail_menu_unread_only),
            onClick = onFilter,
            modifier = Modifier.semantics { toggleableState = if (unreadOnly) ToggleableState.On else ToggleableState.Off },
            size = GlassDefaults.ToolbarButton,
            prominent = unreadOnly,
        )
    }
    if (unreadOnly) {
        val page = MiuixTheme.colorScheme.background
        Column(
            // Bare text over the list: rows fade out behind it.
            Modifier.weight(1f).height(GlassDefaults.ToolbarButton).drawBehind {
                val brush = Brush.radialGradient(
                    0f to page,
                    0.6f to page.copy(alpha = 0.92f),
                    1f to page.copy(alpha = 0f),
                    radius = size.height,
                )
                scale(scaleX = size.width / 2 / size.height, scaleY = 1f) { drawCircle(brush, radius = size.height) }
            },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.mail_filter_by), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
            Text(
                stringResource(R.string.mail_view_unread),
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    } else {
        GlassSearchButton(stringResource(UiR.string.common_search), onClick = onSearch, modifier = Modifier.weight(1f))
    }
    GlassIconButton(
        DamailIcons.Edit,
        stringResource(R.string.mail_compose),
        onClick = onCompose,
        size = GlassDefaults.ToolbarButton,
    )
}

/** A word inside the glass capsule the page puts around its navigation icon. */
@Composable
private fun BarText(text: String, onClick: () -> Unit) {
    Box(
        Modifier.height(
            GlassDefaults.BarButton,
        ).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

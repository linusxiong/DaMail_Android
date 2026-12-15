package app.damail.android.feature.mail.list

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.ActionMenu
import app.damail.android.feature.mail.component.ConfirmDialog
import app.damail.android.feature.mail.component.EventToasts
import app.damail.android.feature.mail.component.MailDrawer
import app.damail.android.feature.mail.component.RowCallbacks
import app.damail.android.feature.mail.component.SelectionBar
import app.damail.android.feature.mail.component.SelectionFacts
import app.damail.android.feature.mail.component.ThreadListView
import app.damail.android.feature.mail.component.filterTitle
import app.damail.android.feature.mail.component.rememberSearchLang
import app.damail.android.feature.mail.data.mailRepository
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** Room kept below the last row so the compose button never covers it. */
private val FabClearance = 84.dp

/**
 * The mail tab ([onBack] null, [bottomInset] = bottom bar height) and pushed mailbox pages: a thread
 * list with search, compose, long-press multi-select and the actions behind it. Only the tab root has the
 * navigation drawer (views, categories, labels, mailboxes) behind a menu button; pushed pages go back.
 */
@Composable
internal fun MailListScreen(initialFilter: MailFilter, bottomInset: Dp, onBack: (() -> Unit)?, vmKey: String?) {
    val vm = graphViewModel(key = vmKey) { graph -> MailListViewModel(graph.mailRepository(), graph.liveEvents.events, initialFilter) }
    val uiState = vm.state.collectAsStateWithLifecycle()
    val ui = uiState.value
    val list = ui.list
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    val lang = rememberSearchLang()
    val selection = remember(uiState) { derivedStateOf { uiState.value.list.selected } }
    val selecting = list.selecting
    val isTab = onBack == null

    var showDrawer by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var confirmMarkRead by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    BackHandler(enabled = selecting) { vm.clearSelection() }
    // A tab that was left and re-entered, or an app brought back, shows counters from before.
    LifecycleResumeEffect(vm) {
        vm.onResume()
        onPauseOrDispose {}
    }
    EventToasts(vm.events)

    val rowCallbacks =
        remember(vm, navigator, haptics) {
            RowCallbacks(
                onOpen = { navigator.push(Route.Thread(it.threadId)) },
                onToggle = vm::toggleSelect,
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.toggleSelect(it)
                },
                onSwipe = { action, id -> vm.act(action, setOf(id)) },
            )
        }

    val title = filterTitle(list.filter, ui.nav)
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val unread = unreadCount(list.filter, ui.nav)
    val menuItems =
        buildList {
            if (ui.context.canFilterUnread) {
                add(
                    DropdownItem(text = stringResource(R.string.mail_menu_unread_only), selected = list.unreadOnly, onClick = {
                        vm.setUnreadOnly(!list.unreadOnly)
                    }),
                )
            }
            if (canMarkAllRead(list.filter, ui.nav) && unread != 0) {
                add(DropdownItem(text = stringResource(R.string.mail_menu_mark_all_read), onClick = { confirmMarkRead = true }))
            }
            if (ui.context.canSync) {
                val all = !ui.context.scopedToSingle && ui.nav.accounts.count { it.enabled } > 1
                add(
                    DropdownItem(
                        text = stringResource(if (all) R.string.mail_menu_sync_all else R.string.mail_menu_sync),
                        enabled = !ui.syncing,
                        onClick = vm::sync,
                    ),
                )
            }
        }

    PageScaffold(
        title = if (selecting) pluralStringResource(R.plurals.mail_selected, list.selected.size, list.selected.size) else title,
        onBack = if (selecting) vm::clearSelection else onBack,
        bottomInset = bottomInset,
        navigationIcon = if (isTab && !selecting) {
            {
                IconButton(onClick = { showDrawer = true }, modifier = Modifier.padding(start = 12.dp)) {
                    Icon(DamailIcons.Menu, contentDescription = stringResource(R.string.mail_drawer_open))
                }
            }
        } else {
            null
        },
        actions = {
            if (!selecting) {
                IconButton(onClick = { navigator.push(Route.Search(list.filter.copy(title = null))) }) {
                    Icon(DamailIcons.Search, contentDescription = stringResource(UiR.string.common_search))
                }
                if (menuItems.isNotEmpty()) {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(DamailIcons.More, contentDescription = stringResource(UiR.string.common_more))
                        }
                        ActionMenu(show = showMenu, items = menuItems, onDismiss = { showMenu = false })
                    }
                }
            }
        },
        floatingActionButton = {
            if (!selecting) {
                FloatingActionButton(
                    onClick = { navigator.push(Route.Compose()) },
                    modifier = Modifier.padding(bottom = if (isTab) (bottomInset - navBarInset).coerceAtLeast(0.dp) else 0.dp),
                ) {
                    Icon(
                        DamailIcons.Edit,
                        contentDescription = stringResource(R.string.mail_compose),
                        tint = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        },
        bottomBar = {
            if (selecting) {
                val facts = remember(list.items, list.selected) { SelectionFacts(list.items.filter { it.threadId in list.selected }) }
                SelectionBar(
                    facts = facts,
                    context = ui.context,
                    bottomPadding = if (isTab) bottomInset else navBarInset,
                    onAction = { action -> if (action == RowAction.Delete) confirmDelete = true else vm.act(action) },
                    onSelectAll = vm::selectAll,
                )
            }
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        val contentPadding =
            PaddingValues(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
                bottom = padding.calculateBottomPadding() + if (selecting) 0.dp else FabClearance,
            )
        ThreadListView(
            state = list,
            context = ui.context,
            nav = ui.nav,
            selection = selection,
            contentPadding = contentPadding,
            rowCallbacks = rowCallbacks,
            onRefresh = vm::refresh,
            onLoadMore = vm::loadMore,
            onRetry = vm::retry,
            onRetryMore = vm::retryLoadMore,
        )
    }

    if (isTab) {
        MailDrawer(
            show = showDrawer,
            nav = ui.nav,
            current = list.filter,
            lang = lang,
            onPick = {
                showDrawer = false
                vm.setFilter(it)
            },
            onDismiss = { showDrawer = false },
        )
    }
    ConfirmDialog(
        show = confirmMarkRead,
        title =
        if (unread != null && unread > 0) {
            pluralStringResource(R.plurals.mail_mark_all_read_title_n, unread, unread, title)
        } else {
            stringResource(R.string.mail_mark_all_read_title, title)
        },
        confirmText = stringResource(R.string.mail_menu_mark_all_read),
        onConfirm = vm::markAllRead,
        onDismiss = { confirmMarkRead = false },
    )
    ConfirmDialog(
        show = confirmDelete,
        title = pluralStringResource(R.plurals.mail_delete_forever_title, list.selected.size, list.selected.size),
        confirmText = stringResource(R.string.mail_action_delete_forever),
        onConfirm = { vm.act(RowAction.Delete) },
        onDismiss = { confirmDelete = false },
    )
}

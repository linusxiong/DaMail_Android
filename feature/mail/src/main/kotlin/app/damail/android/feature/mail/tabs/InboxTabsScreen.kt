package app.damail.android.feature.mail.tabs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.GroupButtonRow
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.GroupSwitchRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.rememberSearchLang
import app.damail.android.feature.mail.data.MailNav
import app.damail.android.feature.mail.data.mailRepository
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The tabs over the inbox (ADR 0029): on or off, their order, which ones there are. A row opens [InboxTabEditScreen]. */
@Composable
internal fun InboxTabsScreen() {
    val vm = graphViewModel { InboxTabsViewModel(it.mailRepository(), it.settingsStore, it.appScope) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val scroll = rememberScrollState()
    val reorder = rememberReorderState(scroll, vm::reorder)
    var confirmRestore by rememberSaveable { mutableStateOf(false) }

    PageScaffold(title = stringResource(R.string.mail_tabs_title), onBack = rememberPop()) { padding ->
        val ui = state ?: return@PageScaffold
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(padding)) {
            GroupCard(Modifier.padding(top = 8.dp)) {
                GroupSwitchRow(
                    title = stringResource(R.string.mail_menu_categories),
                    checked = ui.enabled,
                    onCheckedChange = vm::setEnabled,
                    divider = false,
                )
            }
            AnimatedVisibility(ui.enabled) {
                Column {
                    GroupCard(Modifier.padding(top = GroupDefaults.Gap)) {
                        FixedTabRow(stringResource(R.string.mail_tab_primary), primary = true)
                        TabRows(ui.tabs, ui.nav, reorder) { navigator.push(Route.InboxTabEdit(it)) }
                        FixedTabRow(stringResource(R.string.mail_tab_all), primary = false)
                    }
                    if (ui.canAdd) {
                        GroupCard(Modifier.padding(top = GroupDefaults.Gap)) {
                            GroupRow(
                                title = stringResource(R.string.mail_tabs_add),
                                titleColor = MiuixTheme.colorScheme.primary,
                                divider = false,
                                onClick = { navigator.push(Route.InboxTabEdit()) },
                            )
                        }
                    }
                    if (!ui.isDefault) {
                        GroupCard(Modifier.padding(top = GroupDefaults.Gap)) {
                            GroupButtonRow(
                                text = stringResource(R.string.mail_tabs_restore),
                                color = MiuixTheme.colorScheme.error,
                                onClick = { confirmRestore = true },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(GroupDefaults.Gap))
        }
    }

    AppAlert(
        show = confirmRestore,
        title = stringResource(R.string.mail_tabs_restore_title),
        confirmText = stringResource(R.string.mail_tabs_restore_confirm),
        destructive = true,
        onConfirm = {
            confirmRestore = false
            vm.restoreDefaults()
        },
        onDismissRequest = { confirmRestore = false },
    )
}

/** "Primary" and "All Mail": always there, at the ends. */
@Composable
private fun FixedTabRow(title: String, primary: Boolean) {
    GroupRow(
        title = title,
        icon = if (primary) DamailIcons.Primary else DamailIcons.AllInbox,
        iconBackground = if (primary) PrimaryTabColor else AllMailTabColor,
        divider = primary,
    )
}

@Composable
private fun TabRows(tabs: List<InboxTabSpec>, nav: MailNav, reorder: ReorderState, onOpen: (String) -> Unit) {
    val ids = remember(tabs) { tabs.map { it.id } }
    val byId = remember(tabs) { tabs.associateBy { it.id } }
    ReorderColumn(reorder, ids) { id ->
        val tab = byId.getValue(id)
        TabRow(tab, contentText(tab, nav), ids.indexOf(id), ids.size, reorder) { onOpen(id) }
    }
}

@Composable
private fun contentText(tab: InboxTabSpec, nav: MailNav): String {
    val lang = rememberSearchLang()
    val none = stringResource(R.string.mail_tabs_none)
    val separator = stringResource(R.string.mail_participant_sep)
    return remember(tab, nav, lang, none, separator) { contentNames(tab, nav, lang).joinToString(separator).ifEmpty { none } }
}

@Composable
private fun TabRow(tab: InboxTabSpec, content: String, index: Int, count: Int, reorder: ReorderState, onOpen: () -> Unit) {
    val up = stringResource(R.string.mail_tabs_move_up)
    val down = stringResource(R.string.mail_tabs_move_down)
    // Read again when it changes, so a screen reader hears where the row went.
    val position = stringResource(R.string.mail_tabs_position, index + 1, count)
    GroupRow(
        title = tab.title(),
        modifier =
        Modifier
            .semantics {
                stateDescription = position
                customActions =
                    listOfNotNull(
                        if (index > 0) moveAction(up) { reorder.step(tab.id, -1) } else null,
                        if (index < count - 1) moveAction(down) { reorder.step(tab.id, 1) } else null,
                    )
            }.clickable(role = Role.Button, onClick = onOpen)
            .reorderOnLongPress(reorder, tab.id)
            // Chinese lines are higher than Latin ones: rows of both are still equal.
            .heightIn(min = 62.dp),
        icon = tab.icon.vector,
        iconBackground = tab.color.color,
        summary = content,
        summaryMaxLines = 1,
        trailing = { Handle(Modifier.reorderHandle(reorder, tab.id)) },
    )
}

private fun moveAction(label: String, move: () -> Unit) = CustomAccessibilityAction(label) {
    move()
    true
}

/** 60 × 56 dp to touch, up to the edge of the card, without making the row higher or its text narrower. */
@Composable
private fun Handle(modifier: Modifier) {
    Box(
        Modifier
            .layout { measurable, _ ->
                val target = measurable.measure(Constraints.fixed(60.dp.roundToPx(), 56.dp.roundToPx()))
                val height = 40.dp.roundToPx()
                layout(target.width - GroupDefaults.Inset.roundToPx(), height) { target.placeRelative(0, (height - target.height) / 2) }
            }.then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            DamailIcons.DragHandle,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.65f),
        )
    }
}

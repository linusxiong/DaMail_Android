package app.damail.android.feature.mail.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.settings.InboxTabSpec
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.GroupButtonRow
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupHeader
import app.damail.android.core.ui.component.GroupItem
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.glass.GlassTextButton
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.rememberSearchLang
import app.damail.android.feature.mail.data.mailRepository
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/** With more labels than this only the first [LABELS_SHOWN] and all that belong to the tab are listed at first. */
private const val LABELS_MAX = 9
private const val LABELS_SHOWN = 6

/** Font scale from which on two texts do not fit next to each other. */
private const val LARGE_TEXT = 1.5f

private enum class Asking { Delete, Discard }

/**
 * One tab over the inbox: its name, color, icon, and the AI categories and labels in it. Changes to an existing tab are
 * stored at once, as in the iOS settings; a new one ([id] is null) is added with "Done".
 */
@Composable
internal fun InboxTabEditScreen(id: String?) {
    val vm = graphViewModel { InboxTabEditViewModel(id, it.mailRepository(), it.settingsStore, it.appScope) }
    val state by vm.state.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    var asking by rememberSaveable { mutableStateOf<Asking?>(null) }
    val hasContent = state?.hasContent == true

    LaunchedEffect(missing) { if (missing) navigator.pop() }
    BackHandler(enabled = hasContent) { asking = Asking.Discard }

    PageScaffold(
        title = stringResource(if (id == null) R.string.mail_tabs_new else R.string.mail_tabs_edit),
        onBack = { if (hasContent) asking = Asking.Discard else navigator.pop() },
        largeTitle = false,
        groupActions = false,
        actions = {
            if (id == null) {
                GlassTextButton(
                    text = stringResource(UiR.string.common_done),
                    onClick = { if (vm.finish()) navigator.pop() },
                    enabled = state?.canFinish == true,
                    prominent = state?.canFinish == true,
                )
            }
        },
    ) { padding ->
        state?.let { ui -> TabForm(ui, vm, padding) { asking = Asking.Delete } }
    }

    EditAlerts(
        asking,
        name = state?.tab?.title().orEmpty(),
        onDismiss = { asking = null },
        onDelete = {
            asking = null
            if (vm.delete()) navigator.pop()
        },
        onDiscard = {
            asking = null
            navigator.pop()
        },
    )
}

@Composable
private fun EditAlerts(asking: Asking?, name: String, onDismiss: () -> Unit, onDelete: () -> Unit, onDiscard: () -> Unit) {
    AppAlert(
        show = asking == Asking.Delete,
        title = stringResource(R.string.mail_tabs_delete_title, name),
        message = stringResource(R.string.mail_tabs_delete_message),
        confirmText = stringResource(UiR.string.common_delete),
        destructive = true,
        onConfirm = onDelete,
        onDismissRequest = onDismiss,
    )
    AppAlert(
        show = asking == Asking.Discard,
        title = stringResource(R.string.mail_tabs_discard_title),
        confirmText = stringResource(R.string.mail_tabs_discard),
        destructive = true,
        onConfirm = onDiscard,
        onDismissRequest = onDismiss,
    )
}

@Composable
private fun TabForm(ui: InboxTabEditState, vm: InboxTabEditViewModel, padding: PaddingValues, onDelete: () -> Unit) {
    val lang = rememberSearchLang()
    val categories = remember(ui.nav) { categoryChoices(ui.nav) }
    // The labels that are checked when the page opens come first; they stay there while the user checks others.
    val own = rememberSaveable { ui.tab.labels.toLongArray() }
    val labels = remember(ui.nav, own, lang) { labelChoices(ui.nav, own.toSet(), lang) }
    var allLabels by rememberSaveable { mutableStateOf(false) }
    val shown = if (allLabels || labels.size <= LABELS_MAX) labels else labels.take(maxOf(LABELS_SHOWN, labels.count { it.id in own }))
    val categoriesTitle = stringResource(R.string.mail_tabs_ai)
    val labelsTitle = stringResource(R.string.mail_section_labels)

    val list = rememberLazyListState()
    HideKeyboardOnDrag(list)
    LazyColumn(Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding(), state = list, contentPadding = padding) {
        item(key = "look", contentType = "look") { LookCard(ui.tab, ui.isNew, vm::setName) }
        item(key = "colors", contentType = "colors") { ColorCard(ui.tab.color, vm::setColor) }
        item(key = "icons", contentType = "icons") { IconCard(ui.tab.icon, ui.tab.color.color, vm::setIcon) }
        choices(categoriesTitle, "category", categories, ui.tab.categories, ui::ownerOfCategory, vm::setCategory)
        choices(labelsTitle, "label", shown, ui.tab.labels, ui::ownerOfLabel, vm::setLabel, more = shown.size < labels.size) {
            allLabels = true
        }
        if (!ui.isNew) {
            item(key = "delete", contentType = "button") {
                GroupCard(Modifier.padding(top = GroupDefaults.Gap)) {
                    GroupButtonRow(
                        text = stringResource(R.string.mail_tabs_delete),
                        color = MiuixTheme.colorScheme.error,
                        onClick = onDelete,
                    )
                }
            }
        }
        item(key = "end", contentType = "spacer") { Spacer(Modifier.height(GroupDefaults.Gap)) }
    }
}

/** A card of rows to check, one list item each; nothing at all without rows. [more]: the last row shows the rest. */
private fun <T> LazyListScope.choices(
    title: String,
    key: String,
    rows: List<Choice<T>>,
    checked: Set<T>,
    owner: (T) -> InboxTabSpec?,
    onCheck: (T, Boolean) -> Unit,
    more: Boolean = false,
    onMore: () -> Unit = {},
) {
    if (rows.isEmpty()) return
    item(key = key, contentType = "header") { GroupHeader(title) }
    itemsIndexed(rows, key = { _, row -> "$key:${row.id}" }, contentType = { _, _ -> "choice" }) { i, row ->
        val last = i == rows.lastIndex && !more
        val on = row.id in checked
        GroupItem(first = i == 0, last = last) {
            ChoiceRow(row.name, row.color, on, if (on) null else owner(row.id)?.title(), divider = !last) { onCheck(row.id, it) }
        }
    }
    if (more) {
        item(key = "$key-more", contentType = "more") {
            GroupItem(first = false, last = true) {
                GroupRow(
                    title = stringResource(R.string.mail_search_show_all),
                    titleColor = MiuixTheme.colorScheme.primary,
                    // Under the names of the rows above.
                    leading = {},
                    divider = false,
                    onClick = onMore,
                )
            }
        }
    }
}

/**
 * [owner]: the tab that has it now; checking the row takes it from there. With large text there is no room for both on one
 * line, so it goes under the name.
 */
@Composable
private fun ChoiceRow(name: String, color: Color, checked: Boolean, owner: String?, divider: Boolean, onCheck: (Boolean) -> Unit) {
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT
    GroupRow(
        title = name,
        summary = owner.takeIf { stacked },
        summaryMaxLines = 1,
        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheck),
        leading = { Box(Modifier.size(14.dp).background(color, CircleShape)) },
        divider = divider,
        trailing = {
            if (checked) {
                Icon(
                    DamailIcons.Check,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 12.dp).size(24.dp),
                    tint = MiuixTheme.colorScheme.primary,
                )
            } else if (owner != null && !stacked) {
                Text(
                    owner,
                    modifier = Modifier.padding(start = 12.dp).widthIn(max = 130.dp),
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

/** Scrolling to the categories puts the keyboard of the name away. */
@Composable
private fun HideKeyboardOnDrag(list: LazyListState) {
    val focus = LocalFocusManager.current
    LaunchedEffect(list, focus) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) focus.clearFocus() } }
}

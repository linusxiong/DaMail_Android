package app.damail.android.feature.mail.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.ConfirmDialog
import app.damail.android.feature.mail.component.EventToasts
import app.damail.android.feature.mail.component.RowCallbacks
import app.damail.android.feature.mail.component.SelectionBar
import app.damail.android.feature.mail.component.SelectionFacts
import app.damail.android.feature.mail.component.ServerColors
import app.damail.android.feature.mail.component.ThreadListView
import app.damail.android.feature.mail.component.filterTitle
import app.damail.android.feature.mail.component.rememberSearchLang
import app.damail.android.feature.mail.data.mailRepository
import app.damail.android.feature.mail.list.RowAction
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

/**
 * Search page: a query field that understands the DaMail search syntax (also in Chinese), quick
 * filters, recent searches and completions while typing, condition chips for the submitted query,
 * and the results as a normal thread list. The sparkle button runs an AI (natural-language) search.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchScreen(scope: MailFilter) {
    val vm = graphViewModel { graph -> SearchViewModel(graph.mailRepository(), scope) }
    val uiState = vm.state.collectAsStateWithLifecycle()
    val ui = uiState.value
    val list = ui.list
    val lang = rememberSearchLang()
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val pop = rememberPop()
    val selection = remember(uiState) { derivedStateOf { uiState.value.list.selected } }
    val aiMode = ui.ai !is AiState.Off
    val selecting = list.selecting && !aiMode && ui.submitted.isNotEmpty()

    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var focused by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!ui.showResults) focusRequester.requestFocus() }

    BackHandler(enabled = selecting) { vm.clearSelection() }
    EventToasts(vm.events)

    fun show(raw: String) {
        input = TextFieldValue(raw, TextRange(raw.length))
    }

    fun search(raw: String) {
        val normalized = normalizeQuery(raw)
        if (normalized.isEmpty()) {
            vm.clear()
        } else {
            vm.submit(raw)
            show(localizeQuery(normalized, lang))
        }
        keyboard?.hide()
        focusManager.clearFocus()
    }

    fun runAi() {
        if (input.text.isBlank()) return
        vm.submitAi(input.text)
        keyboard?.hide()
        focusManager.clearFocus()
    }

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
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val suggestionsShown = focused || !ui.showResults
    val groups =
        remember(input.text, input.selection.start, lang, ui.nav, ui.history) {
            suggestions(input.text, input.selection.start, lang, ui.nav, ui.history)
        }

    PageScaffold(
        title = if (selecting) {
            pluralStringResource(
                R.plurals.mail_selected,
                list.selected.size,
                list.selected.size,
            )
        } else {
            stringResource(UiR.string.common_search)
        },
        onBack = if (selecting) vm::clearSelection else pop,
        largeTitle = false,
        bottomBar = {
            if (selecting) {
                val facts = remember(list.items, list.selected) { SelectionFacts(list.items.filter { it.threadId in list.selected }) }
                SelectionBar(
                    facts = facts,
                    context = ui.context,
                    bottomPadding = navBarInset,
                    onAction = { action -> if (action == RowAction.Delete) confirmDelete = true else vm.act(action) },
                    onSelectAll = vm::selectAll,
                )
            }
        },
    ) { padding ->
        val bottom = padding.calculateBottomPadding()
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            SearchField(
                value = input,
                aiMode = aiMode,
                onValueChange = {
                    input = it
                    if (it.text.isEmpty() && ui.showResults) vm.clear()
                },
                onSearch = { if (aiMode) runAi() else search(input.text) },
                onAi = { if (aiMode) vm.backToPlain() else runAi() },
                onClear = {
                    show("")
                    vm.clear()
                },
                modifier = Modifier.focusRequester(focusRequester).onFocusChanged { focused = it.isFocused },
            )
            val scopeNarrow = ui.scope.copy(title = null) != MailFilter(view = MailView.All)
            val chips = remember(ui.submitted) { if (aiMode) emptyList() else tokenize(ui.submitted) }
            val showChips = !suggestionsShown && chips.isNotEmpty()
            if (scopeNarrow || showChips) {
                FlowRow(
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (scopeNarrow) {
                        ConditionChip(
                            filterTitle(ui.scope, ui.nav),
                            stringResource(R.string.mail_search_scope_remove),
                            onRemove = vm::widenScope,
                        )
                    }
                    (if (showChips) chips else emptyList()).forEachIndexed { index, token ->
                        val label = localizeQuery(token.text, lang)
                        ConditionChip(label, stringResource(R.string.mail_search_remove_condition, label), onRemove = {
                            val next = removeToken(ui.submitted, index)
                            if (next.isBlank()) {
                                show("")
                                vm.clear()
                            } else {
                                search(next)
                            }
                        })
                    }
                    if (showChips && chips.size > 1) {
                        TextButton(text = stringResource(R.string.mail_search_clear_all), onClick = {
                            show("")
                            vm.clear()
                        })
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    suggestionsShown ->
                        SuggestionPanel(
                            groups = groups,
                            lang = lang,
                            bottomPadding = bottom,
                            onPick = { s ->
                                when (s.kind) {
                                    SuggestionKind.Quick -> search(localizeQuery(toggleToken(input.text, s.insert), lang))

                                    SuggestionKind.History -> search(localizeQuery(s.insert, lang))

                                    SuggestionKind.Key, SuggestionKind.Value -> {
                                        val word = wordAt(input.text, input.selection.start)
                                        val r = replaceWord(input.text, word.start, word.end, s.insert)
                                        input = TextFieldValue(r.value, TextRange(r.cursor))
                                    }
                                }
                            },
                            onRemoveHistory = vm::removeHistory,
                            onClearHistory = vm::clearHistory,
                        )

                    aiMode ->
                        AiResults(
                            state = ui.ai,
                            contentPadding = PaddingValues(bottom = bottom),
                            onOpen = { navigator.push(Route.Thread(it)) },
                            onRetry = vm::retryAi,
                            onPlain = {
                                vm.backToPlain()
                                show(localizeQuery(ui.submitted, lang))
                            },
                        )

                    ui.showResults ->
                        ThreadListView(
                            state = list,
                            context = ui.context,
                            nav = ui.nav,
                            selection = selection,
                            contentPadding = PaddingValues(bottom = bottom),
                            rowCallbacks = rowCallbacks,
                            onRefresh = vm::refresh,
                            onLoadMore = vm::loadMore,
                            onRetry = vm::retry,
                            onRetryMore = vm::retryLoadMore,
                        )
                }
            }
        }
    }

    ConfirmDialog(
        show = confirmDelete,
        title = pluralStringResource(R.plurals.mail_delete_forever_title, list.selected.size, list.selected.size),
        confirmText = stringResource(R.string.mail_action_delete_forever),
        onConfirm = { vm.act(RowAction.Delete) },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun SearchField(
    value: TextFieldValue,
    aiMode: Boolean,
    onValueChange: (TextFieldValue) -> Unit,
    onSearch: () -> Unit,
    onAi: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        label = stringResource(UiR.string.common_search),
        useLabelAsPlaceholder = true,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        // miuix puts the text box right after the leading icon and adds no start padding when there is one: the gap is ours.
        leadingIcon = {
            Icon(DamailIcons.Search, contentDescription = null, modifier = Modifier.padding(start = LeadingIconStart, end = LeadingIconEnd))
        },
        trailingIcon = {
            Row(Modifier.padding(end = TrailingEnd), verticalAlignment = Alignment.CenterVertically) {
                if (value.text.isNotEmpty()) {
                    IconButton(onClick = onClear) { Icon(DamailIcons.Close, contentDescription = stringResource(UiR.string.common_cancel)) }
                }
                IconButton(onClick = onAi, enabled = aiMode || value.text.isNotBlank()) {
                    Icon(
                        DamailIcons.Sparkle,
                        contentDescription = stringResource(R.string.mail_ai_search),
                        // The sparkle fills its whole 24 dp viewport (22 dp of ink); the magnifier's ink is 18 dp.
                        modifier = Modifier.size(SparkleSize),
                        tint = if (aiMode) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        },
    )
}

private val LeadingIconStart = 14.dp
private val LeadingIconEnd = 10.dp
private val TrailingEnd = 6.dp
private val SparkleSize = 20.dp

/** Longest a suggestion chip grows; a long query is cut with an ellipsis instead of filling the row. */
private val ChipMaxWidth = 220.dp
private val PageMargin = 16.dp

/**
 * Clear-history button: 48 dp wide around a 24 dp icon whose ink stops 2 dp short of the icon box,
 * so 2 dp from the screen edge puts the ink on the 16 dp page margin.
 */
private val ClearIconEnd = 2.dp

@Composable
private fun ConditionChip(text: String, removeDescription: String, onRemove: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
            .clickable(onClickLabel = removeDescription, onClick = onRemove)
            .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, fontSize = 13.sp, color = MiuixTheme.colorScheme.primary, maxLines = 1)
        Icon(
            DamailIcons.Close,
            contentDescription = removeDescription,
            tint = MiuixTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SuggestionPanel(
    groups: List<SuggestionGroup>,
    lang: SearchLang,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onPick: (Suggestion) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = bottomPadding + 16.dp)) {
        groups.forEach { group ->
            when (group.kind) {
                GroupKind.Quick -> {
                    SmallTitle(text = stringResource(R.string.mail_search_quick))
                    FlowRow(
                        Modifier.padding(horizontal = PageMargin),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        group.items.forEach { s -> SuggestionChip(s.titleText(lang), on = s.on, onClick = { onPick(s) }) }
                    }
                }

                GroupKind.Recent -> {
                    val remove = stringResource(R.string.mail_search_remove_recent)
                    Row(Modifier.fillMaxWidth().padding(end = ClearIconEnd), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SmallTitle(text = stringResource(R.string.mail_search_recent)) }
                        IconButton(onClick = onClearHistory, minWidth = 48.dp, minHeight = 48.dp) {
                            Icon(DamailIcons.DeleteSweep, contentDescription = stringResource(R.string.mail_search_clear_history))
                        }
                    }
                    FlowRow(
                        Modifier.padding(horizontal = PageMargin).padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        group.items.forEach { s ->
                            SuggestionChip(
                                s.titleText(lang),
                                on = false,
                                onClick = { onPick(s) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onRemoveHistory(s.insert)
                                },
                                longClickLabel = remove,
                            )
                        }
                    }
                }

                GroupKind.Keys -> {
                    SmallTitle(text = stringResource(R.string.mail_search_conditions))
                    GroupCard { group.items.forEach { s -> SuggestionRow(s, lang, onPick) } }
                }

                GroupKind.Values -> {
                    val title = group.key?.let { keyRes(it) }?.let { stringResource(it) }
                    if (title != null) SmallTitle(text = title)
                    GroupCard { group.items.forEach { s -> SuggestionRow(s, lang, onPick) } }
                }
            }
        }
    }
}

/** A rounded pill used for quick filters and recent searches. [onLongClick] is optional (recent searches remove themselves). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionChip(
    text: String,
    on: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
) {
    Text(
        text,
        modifier =
        Modifier
            .widthIn(max = ChipMaxWidth)
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) MiuixTheme.colorScheme.primary.copy(alpha = 0.16f) else MiuixTheme.colorScheme.surfaceContainer)
            .combinedClickable(role = Role.Button, onLongClickLabel = longClickLabel, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        fontSize = 14.sp,
        color = if (on) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun GroupCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp), insideMargin = PaddingValues(), content = content)
}

@Composable
private fun SuggestionRow(s: Suggestion, lang: SearchLang, onPick: (Suggestion) -> Unit) {
    val desc = s.descText()
    BasicComponent(
        startAction = s.color?.let { color ->
            { Box(Modifier.size(10.dp).background(ServerColors.parse(color, MiuixTheme.colorScheme.primary), CircleShape)) }
        },
        endActions = {
            if (desc != null) Text(desc, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1)
        },
        onClick = { onPick(s) },
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(s.titleText(lang), fontSize = 16.sp, maxLines = 1)
    }
}

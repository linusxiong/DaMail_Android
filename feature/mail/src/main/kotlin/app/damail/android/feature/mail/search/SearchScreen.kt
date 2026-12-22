package app.damail.android.feature.mail.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.ThreadSummary
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.component.ConfirmDialog
import app.damail.android.feature.mail.component.EventToasts
import app.damail.android.feature.mail.component.MoveSheet
import app.damail.android.feature.mail.component.RowCallbacks
import app.damail.android.feature.mail.component.SelectionBar
import app.damail.android.feature.mail.component.SelectionFacts
import app.damail.android.feature.mail.component.ThreadListView
import app.damail.android.feature.mail.component.filterTitle
import app.damail.android.feature.mail.component.rememberRowTexts
import app.damail.android.feature.mail.component.rememberSearchLang
import app.damail.android.feature.mail.data.mailRepository
import app.damail.android.feature.mail.list.RowAction
import top.yukonga.miuix.kmp.basic.Text
import app.damail.android.core.ui.R as UiR

/**
 * Search page, laid out like Mail on iOS 26: the field floats at the bottom on top of the keyboard, everything else is
 * plain rows that scroll beneath it. The field understands the DaMail search syntax (also in Chinese); before a search
 * the page lists recent searches, quick filters and completions, after it the results as a normal thread list with the
 * conditions as capsules above the field and the scope (all mail or the list it was opened from) at the top.
 * The sparkle in the field runs an AI (natural-language) search instead.
 */
@Composable
internal fun SearchScreen(scope: MailFilter) {
    val vm = graphViewModel { graph -> SearchViewModel(graph.mailRepository(), scope) }
    val uiState = vm.state.collectAsStateWithLifecycle()
    val ui = uiState.value
    val list = ui.list
    val lang = rememberSearchLang()
    val navigator = LocalNavigator.current
    val keyboard = LocalSoftwareKeyboardController.current
    val pop = rememberPop()
    val selection = remember(uiState) { derivedStateOf { uiState.value.list.selected } }
    val aiMode = ui.ai !is AiState.Off
    val selecting = list.selecting && !aiMode && ui.submitted.isNotEmpty()

    // Stays in Compose: a round trip through the view model would break the input method's composition (docs/mistakes.md).
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(localizeQuery(ui.submitted, lang).let { TextFieldValue(it, TextRange(it.length)) })
    }
    var focused by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    // What the folder list is about: it still shows while the sheet closes and the selection is gone.
    var toMove by remember { mutableStateOf(emptyList<ThreadSummary>()) }
    val fieldFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!ui.showResults) fieldFocus.requestFocus() }

    fun show(raw: String) {
        input = TextFieldValue(raw, TextRange(raw.length))
    }

    // Focus moves to the content instead of being cleared: with a hardware keyboard (no touch mode) Android hands a
    // cleared focus straight back to the field, and the suggestions would cover the results.
    fun leaveField() {
        keyboard?.hide()
        contentFocus.requestFocus()
    }

    fun clear() {
        show("")
        vm.clear()
    }

    fun search(raw: String) {
        val normalized = normalizeQuery(raw)
        if (normalized.isEmpty()) {
            clear()
        } else {
            vm.submit(raw)
            show(localizeQuery(normalized, lang))
        }
        leaveField()
    }

    fun runAi() {
        if (input.text.isBlank()) return
        vm.submitAi(input.text)
        leaveField()
    }

    fun leaveAi() {
        vm.backToPlain()
        if (ui.submitted.isNotEmpty()) show(localizeQuery(ui.submitted, lang))
    }

    fun pick(s: Suggestion) = when (s.kind) {
        SuggestionKind.Run, SuggestionKind.History -> search(s.insert)

        SuggestionKind.Quick -> search(toggleToken(input.text, s.insert))

        SuggestionKind.Key, SuggestionKind.Value -> {
            val word = wordAt(input.text, input.selection.start)
            val r = replaceWord(input.text, word.start, word.end, s.insert)
            input = TextFieldValue(r.value, TextRange(r.cursor))
        }
    }

    // Back undoes one step at a time: the selection, then the suggestions over the results, then the page.
    BackHandler(enabled = focused && ui.showResults) {
        if (!aiMode) show(localizeQuery(ui.submitted, lang))
        leaveField()
    }
    BackHandler(enabled = selecting) { vm.clearSelection() }
    EventToasts(vm.events)

    val suggestionsShown = focused || !ui.showResults
    val groups =
        remember(input.text, input.selection.start, lang, ui.nav, ui.history) {
            val cursor = input.selection.start
            listOfNotNull(wordSearches(input.text, cursor)) + suggestions(input.text, cursor, lang, ui.nav, ui.history)
        }
    val conditions =
        remember(ui.submitted, aiMode, suggestionsShown, lang) {
            if (aiMode || suggestionsShown) emptyList() else conditionsOf(ui.submitted, lang)
        }
    val pageName = stringResource(UiR.string.common_search)

    SearchScaffold(
        modifier = Modifier.semantics { paneTitle = pageName },
        topBar = {
            if (selecting) {
                SelectionTitle(list.selected.size, onCancel = vm::clearSelection)
            } else if (ui.canNarrow && !aiMode && (ui.showResults || input.text.isNotBlank())) {
                ScopeSwitch(
                    options = listOf(stringResource(R.string.mail_search_all_mailboxes), filterTitle(ui.home, ui.nav)),
                    selected = if (ui.everywhere) 0 else 1,
                    onSelect = { vm.searchEverywhere(it == 0) },
                    modifier = Modifier.padding(horizontal = PageMargin).padding(top = 4.dp, bottom = 8.dp),
                )
            }
        },
        bottomBar = {
            if (selecting) {
                val facts = remember(list.items, list.selected) { SelectionFacts(list.items.filter { it.threadId in list.selected }) }
                SelectionBar(
                    facts = facts,
                    context = ui.context,
                    bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    onAction = { action -> if (action == RowAction.Delete) confirmDelete = true else vm.act(action) },
                    onSelectAll = vm::selectAll,
                    onMove = {
                        toMove = list.items.filter { it.threadId in list.selected }
                        moving = true
                    },
                )
            } else {
                SearchBottomBar(
                    value = input,
                    onValueChange = {
                        input = it
                        if (it.text.isEmpty() && ui.showResults) vm.clear()
                    },
                    aiMode = aiMode,
                    conditions = conditions,
                    onRemoveCondition = { search(removeToken(ui.submitted, it.index)) },
                    onSearch = { if (aiMode) runAi() else search(input.text) },
                    onAi = { if (aiMode) leaveAi() else runAi() },
                    onClear = {
                        clear()
                        // Clearing is for typing something else.
                        fieldFocus.requestFocus()
                        keyboard?.show()
                    },
                    onClose = {
                        leaveField()
                        pop()
                    },
                    fieldFocus = fieldFocus,
                    onFocusChange = { focused = it },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().focusRequester(contentFocus).focusTarget()) {
            when {
                suggestionsShown ->
                    SuggestionList(
                        groups = groups,
                        lang = lang,
                        contentPadding = padding,
                        onPick = ::pick,
                        onRemoveHistory = vm::removeHistory,
                        onClearHistory = vm::clearHistory,
                        onDrag = { keyboard?.hide() },
                    )

                aiMode ->
                    AiResults(
                        state = ui.ai,
                        contentPadding = padding,
                        onOpen = { id ->
                            navigator.threadOrder = (ui.ai as? AiState.Done)?.result?.items.orEmpty().map { it.threadId }.distinct()
                            navigator.push(Route.Thread(id))
                        },
                        onRetry = vm::retryAi,
                        onPlain = ::search,
                    )

                else -> PlainResults(vm, ui, selection, padding)
            }
        }
    }

    ConfirmDialog(
        show = confirmDelete,
        title = pluralStringResource(R.plurals.mail_delete_forever_title, list.selected.size, list.selected.size),
        confirmText = stringResource(R.string.mail_action_delete_forever),
        destructive = true,
        onConfirm = { vm.act(RowAction.Delete) },
        onDismiss = { confirmDelete = false },
    )
    MoveSheet(
        show = moving,
        threads = toMove,
        filter = list.filter,
        nav = ui.nav,
        texts = rememberRowTexts(),
        onMove = { vm.move(it, toMove.mapTo(HashSet()) { t -> t.threadId }) },
        onAction = { vm.act(it, toMove.mapTo(HashSet()) { t -> t.threadId }) },
        onDismiss = { moving = false },
    )
}

/** The only place that calls the shared thread list. */
@Composable
private fun PlainResults(vm: SearchViewModel, ui: SearchUiState, selection: State<Set<String>>, contentPadding: PaddingValues) {
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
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
    ThreadListView(
        state = ui.list,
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

/** Top row while rows are selected: a round cancel button and the count in the middle, at the height of every page's bar. */
@Composable
private fun SelectionTitle(count: Int, onCancel: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = PageMargin)) {
        GlassIconButton(
            DamailIcons.Close,
            stringResource(UiR.string.common_cancel),
            onCancel,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        Text(
            pluralStringResource(R.plurals.mail_selected, count, count),
            modifier = Modifier.align(Alignment.Center).semantics { heading() },
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

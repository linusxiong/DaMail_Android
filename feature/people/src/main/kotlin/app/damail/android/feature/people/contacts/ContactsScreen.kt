package app.damail.android.feature.people.contacts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.ContactRow
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.people.R
import app.damail.android.feature.people.common.EventSnackbar
import app.damail.android.feature.people.common.InlineEmpty
import app.damail.android.feature.people.common.InlineError
import app.damail.android.feature.people.common.InlineLoading
import app.damail.android.feature.people.common.PageMargin
import app.damail.android.feature.people.common.PullRefresh
import app.damail.android.feature.people.common.WithSnackbar
import app.damail.android.feature.people.common.rememberListPadding
import app.damail.android.feature.people.common.rememberOpen
import app.damail.android.feature.people.common.rememberSnackbarState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as UiR

@Composable
internal fun ContactsScreen() {
    val vm = graphViewModel { ContactsViewModel(it.contactsRepository()) }
    val state by vm.state.collectAsStateWithLifecycle()
    ContactsContent(
        state = state,
        events = vm.events,
        onSearch = vm::search,
        onSelect = vm::select,
        onLoadMore = vm::loadMore,
        onRefresh = vm::refreshNow,
        onRetry = vm::retry,
        onSaveAlias = vm::saveAlias,
        onSetIgnored = vm::setIgnored,
        onOpen = rememberOpen(),
    )
}

@Composable
internal fun ContactsContent(
    state: ContactsUiState,
    events: Flow<ContactsEvent>,
    onSearch: (String) -> Unit,
    onSelect: (ContactSort, Boolean) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: suspend () -> Unit,
    onRetry: () -> Unit,
    onSaveAlias: (String, String) -> Unit,
    onSetIgnored: (String, Boolean) -> Unit,
    onOpen: (Route) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    // The contact whose actions are open, and the one whose nickname is being edited (by address, so edits show up live).
    var sheetAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var showSheet by remember { mutableStateOf(false) }
    var aliasAddress by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbars = rememberSnackbarState()
    val ignoredAdded = stringResource(R.string.people_ignored_added)
    val ignoredWithRemoved = stringResource(R.string.people_ignored_added_removed)
    val unignored = stringResource(R.string.people_ignored_removed)
    EventSnackbar(events, snackbars, text = {
        when (it) {
            is ContactsEvent.Failed -> it.error.userMessage()

            is ContactsEvent.Ignored -> if (it.removedInsights >
                0
            ) {
                ignoredWithRemoved.format(it.pattern, it.removedInsights)
            } else {
                ignoredAdded.format(it.pattern)
            }

            is ContactsEvent.Unignored -> unignored.format(it.pattern)
        }
    })
    val contacts = state.contacts
    val sheetContact = contacts?.firstOrNull { it.address == sheetAddress }

    PageScaffold(title = stringResource(R.string.people_contacts_title), onBack = rememberPop()) { padding ->
        WithSnackbar(snackbars, padding) {
            PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
                val listState = rememberLazyListState()
                LaunchedEffect(listState, state.hasMore) {
                    if (state.hasMore) {
                        snapshotFlow {
                            listState.layoutInfo.let { info ->
                                (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                                    info.totalItemsCount - 6
                            }
                        }
                            .distinctUntilChanged()
                            .filter { it }
                            .collect { onLoadMore() }
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.consumeWindowInsets(padding).imePadding(),
                    contentPadding = rememberListPadding(padding),
                ) {
                    item(key = "controls", contentType = "controls") {
                        Controls(
                            state = state,
                            search = search,
                            onSearch = {
                                search = it
                                onSearch(it)
                            },
                            onSelect = onSelect,
                        )
                    }
                    when {
                        state.loading -> item(key = "loading", contentType = "loading") { InlineLoading() }

                        contacts == null -> item(key = "error", contentType = "error") {
                            InlineError(state.error?.userMessage().orEmpty(), onRetry)
                        }

                        else -> {
                            if (state.error != null) {
                                item(key = "refresh-error", contentType = "error-line") { ErrorLine(state.error.userMessage(), onRetry) }
                            }
                            if (contacts.isEmpty()) {
                                item(key = "empty", contentType = "empty") { InlineEmpty(stringResource(emptyText(state))) }
                            } else {
                                items(contacts, key = { it.address }, contentType = { "contact" }) { contact ->
                                    ContactItem(contact) {
                                        sheetAddress = contact.address
                                        showSheet = true
                                    }
                                }
                                if (state.loadingMore) item(key = "more", contentType = "more") { InlineLoading(height = 64.dp) }
                            }
                        }
                    }
                }
            }
        }
    }

    AppBottomSheet(show = showSheet && sheetContact != null, title = sheetContact?.displayName, onDismissRequest = {
        showSheet = false
    }) {
        if (sheetContact != null) {
            ContactActions(
                contact = sheetContact,
                coveredBy = matchedIgnorePattern(sheetContact.address, state.ignorePatterns),
                busy = state.busy,
                onWrite = {
                    showSheet = false
                    onOpen(Route.Compose(to = sheetContact.address))
                },
                onOpenMail = {
                    showSheet = false
                    onOpen(Route.Search(MailFilter(view = MailView.All, query = "from:${sheetContact.address}")))
                },
                onEditAlias = {
                    showSheet = false
                    aliasAddress = sheetContact.address
                },
                onSetIgnored = { onSetIgnored(sheetContact.address, it) },
            )
        }
    }

    val aliasContact = contacts?.firstOrNull { it.address == aliasAddress }
    AliasDialog(
        contact = aliasContact,
        onDismiss = { aliasAddress = null },
        onSave = { alias ->
            aliasContact?.let { onSaveAlias(it.address, alias) }
            aliasAddress = null
        },
    )
}

private fun emptyText(state: ContactsUiState): Int = when {
    state.query.text.isNotBlank() -> R.string.people_contacts_no_match
    state.query.ignoredOnly -> R.string.people_contacts_no_ignored
    else -> R.string.people_contacts_empty
}

@Composable
private fun Controls(state: ContactsUiState, search: String, onSearch: (String) -> Unit, onSelect: (ContactSort, Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextField(
            value = search,
            onValueChange = onSearch,
            label = stringResource(R.string.people_contacts_search),
            singleLine = true,
            // miuix puts the text right after the leading icon: the end padding keeps it off the magnifier (same as mail search).
            leadingIcon = { Icon(DamailIcons.Search, null, Modifier.padding(start = 14.dp, end = 10.dp)) },
            modifier = Modifier.fillMaxWidth(),
        )
        val tabs =
            listOf(
                stringResource(R.string.people_sort_count),
                stringResource(R.string.people_sort_recent),
                stringResource(R.string.people_not_analyzed),
            )
        val selected = if (state.query.ignoredOnly) {
            2
        } else if (state.query.sort == ContactSort.Recent) {
            1
        } else {
            0
        }
        TabRowWithContour(
            tabs = tabs,
            selectedTabIndex = selected,
            onTabSelected = {
                when (it) {
                    0 -> onSelect(ContactSort.Count, false)
                    1 -> onSelect(ContactSort.Recent, false)
                    else -> onSelect(ContactSort.Count, true)
                }
            },
        )
    }
}

@Composable
private fun ErrorLine(message: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin + 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), fontSize = 13.sp, color = MiuixTheme.colorScheme.error)
        Text(
            stringResource(UiR.string.common_retry),
            Modifier.clickable(onClick = onRetry).padding(horizontal = 8.dp, vertical = 14.dp),
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ContactItem(contact: ContactRow, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SenderAvatar(contact.name ?: contact.displayName, contact.address, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(contact.displayName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (contact.alias != null && contact.name != null) "${contact.name} · ${contact.address}" else contact.address,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.people_contact_counts, contact.received, contact.sent) +
                        contact.lastDate?.let { " · ${Dates.short(it)}" }.orEmpty(),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
            if (contact.ignored) {
                Text(stringResource(R.string.people_not_analyzed), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
private fun ContactActions(
    contact: ContactRow,
    coveredBy: String?,
    busy: Boolean,
    onWrite: () -> Unit,
    onOpenMail: () -> Unit,
    onEditAlias: () -> Unit,
    onSetIgnored: (Boolean) -> Unit,
) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(
            contact.address,
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            ArrowPreference(title = stringResource(R.string.people_write), startAction = {
                Icon(DamailIcons.Edit, null)
            }, onClick = onWrite)
            ArrowPreference(title = stringResource(R.string.people_their_mail), startAction = {
                Icon(DamailIcons.Mail, null)
            }, onClick = onOpenMail)
            ArrowPreference(
                title = stringResource(R.string.people_alias),
                summary = contact.alias,
                startAction = { Icon(DamailIcons.Person, null) },
                onClick = onEditAlias,
            )
            SwitchPreference(
                checked = contact.ignored,
                onCheckedChange = onSetIgnored,
                title = stringResource(R.string.people_not_analyzed),
                // A domain entry covers many senders; say which one so switching it off is not a surprise.
                summary = coveredBy?.takeIf { it != contact.address.lowercase() },
                startAction = { Icon(DamailIcons.Visibility, null) },
                enabled = !busy,
            )
        }
    }
}

@Composable
private fun AliasDialog(contact: ContactRow?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember(contact?.address) { mutableStateOf(contact?.alias.orEmpty()) }
    OverlayDialog(show = contact != null, title = stringResource(R.string.people_alias), onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                value = text,
                onValueChange = { text = it.take(100) },
                label = contact?.let { it.name ?: it.address }.orEmpty(),
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row {
                TextButton(stringResource(UiR.string.common_cancel), onDismiss, Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                if (contact?.alias != null) {
                    TextButton(stringResource(R.string.people_alias_clear), { onSave("") }, Modifier.weight(1f))
                    Spacer(Modifier.width(20.dp))
                }
                TextButton(
                    stringResource(UiR.string.common_save),
                    { onSave(text) },
                    Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

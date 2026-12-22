package app.damail.android.feature.people.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.ContactRow
import app.damail.android.core.model.MailView
import app.damail.android.core.ui.component.AlertTextField
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.GroupSwitchRow
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.PageStyle
import app.damail.android.core.ui.component.PullRefresh
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.groupColor
import app.damail.android.core.ui.component.rememberLast
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.MailFilter
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.people.R
import app.damail.android.feature.people.common.ErrorLine
import app.damail.android.feature.people.common.EventSnackbar
import app.damail.android.feature.people.common.GlassMenuButton
import app.damail.android.feature.people.common.GlassSearchField
import app.damail.android.feature.people.common.InlineEmpty
import app.damail.android.feature.people.common.InlineError
import app.damail.android.feature.people.common.InlineLoading
import app.damail.android.feature.people.common.LoadMoreAtEnd
import app.damail.android.feature.people.common.WithSnackbar
import app.damail.android.feature.people.common.rememberListPadding
import app.damail.android.feature.people.common.rememberOpen
import app.damail.android.feature.people.common.rememberSnackbarState
import kotlinx.coroutines.flow.Flow
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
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
    var aliasText by rememberSaveable { mutableStateOf("") }
    // The contact whose mail is no longer to be analyzed, and the one whose whole domain is to be analyzed again: each
    // waits for a yes. Taking a single address off the list does not, it can go right back on.
    var ignoring by rememberSaveable { mutableStateOf<String?>(null) }
    var freeing by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbars = rememberSnackbarState()
    val ignoredAdded = stringResource(R.string.people_ignored_added)
    val ignoredWithRemoved = stringResource(R.string.people_ignored_added_removed)
    val unignored = stringResource(R.string.people_ignored_removed)
    EventSnackbar(events, snackbars, text = {
        when (it) {
            is ContactsEvent.Failed -> it.error.userMessage()

            is ContactsEvent.Ignored ->
                if (it.removedInsights > 0) ignoredWithRemoved.format(it.pattern, it.removedInsights) else ignoredAdded.format(it.pattern)

            is ContactsEvent.Unignored -> unignored.format(it.pattern)
        }
    })
    val contacts = state.contacts
    val sheetContact = contacts?.firstOrNull { it.address == sheetAddress }

    PageScaffold(
        title = stringResource(R.string.people_contacts_title),
        subtitle = if (state.total > 0) pluralStringResource(R.plurals.people_contacts_total, state.total, state.total) else "",
        onBack = rememberPop(),
        // The whole page ends above the keyboard, so the search field in the toolbar rides on top of it.
        modifier = Modifier.background(MiuixTheme.colorScheme.background).imePadding(),
        style = PageStyle.Plain,
        bottomToolbar = {
            GlassSearchField(
                value = search,
                onValueChange = {
                    search = it
                    onSearch(it)
                },
                placeholder = stringResource(R.string.people_contacts_search),
                modifier = Modifier.weight(1f),
            )
            SortButton(state.query, onSelect)
        },
    ) { padding ->
        WithSnackbar(snackbars, padding) {
            PullRefresh(onRefresh = onRefresh, contentPadding = padding) {
                // Another list starts at its top.
                val listState = key(state.shown) { rememberLazyListState() }
                LoadMoreAtEnd(listState, state.hasMore, onLoadMore)
                LazyColumn(state = listState, contentPadding = rememberListPadding(padding)) {
                    when {
                        state.loading -> item(key = "loading", contentType = "loading") { InlineLoading() }

                        contacts == null -> item(key = "error", contentType = "error") {
                            InlineError(state.error?.userMessage().orEmpty(), onRetry)
                        }

                        else -> {
                            // Always there, empty or not: a list keeps its first row in place, so a row added above it would be
                            // behind the title.
                            item(key = "refresh-error", contentType = "error-line") {
                                state.error?.let { ErrorLine(it.userMessage(), onRetry) }
                            }
                            if (contacts.isEmpty()) {
                                item(key = "empty", contentType = "empty") { InlineEmpty(stringResource(emptyText(state))) }
                            } else {
                                itemsIndexed(contacts, key = { _, it ->
                                    it.address
                                }, contentType = { _, _ -> "contact" }) { index, contact ->
                                    ContactItem(contact, state.shown.sort, divider = index < contacts.lastIndex) {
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

    AppBottomSheet(show = showSheet && sheetContact != null, onDismissRequest = { showSheet = false }) {
        if (sheetContact != null) {
            ContactCard(
                contact = sheetContact,
                coveredBy = state.ignoredDomain(sheetContact.address),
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
                    aliasText = sheetContact.alias.orEmpty()
                },
                onSetIgnored = { ignore ->
                    val address = sheetContact.address
                    if (!ignore && state.ignoredDomain(address) == null) {
                        onSetIgnored(address, false)
                    } else {
                        showSheet = false
                        if (ignore) ignoring = address else freeing = address
                    }
                },
            )
        }
    }

    val aliasContact = contacts?.firstOrNull { it.address == aliasAddress }
    AliasDialog(
        contact = aliasContact,
        text = aliasText,
        onText = { aliasText = it },
        onDismiss = { aliasAddress = null },
        onSave = {
            aliasContact?.let { onSaveAlias(it.address, aliasText) }
            aliasAddress = null
        },
    )
    AppAlert(
        show = ignoring != null,
        title = stringResource(R.string.people_ask_ignore, rememberLast(ignoring).orEmpty()),
        message = stringResource(R.string.people_ask_ignore_message),
        confirmText = stringResource(R.string.people_ask_ignore_confirm),
        onConfirm = {
            ignoring?.let { onSetIgnored(it, true) }
            ignoring = null
        },
        onDismissRequest = { ignoring = null },
        destructive = true,
    )
    val domain = freeing?.let(state::ignoredDomain)
    AppAlert(
        show = domain != null,
        title = stringResource(R.string.people_ask_analyze_domain, rememberLast(domain).orEmpty()),
        confirmText = stringResource(R.string.people_ask_analyze_confirm),
        onConfirm = {
            freeing?.let { onSetIgnored(it, false) }
            freeing = null
        },
        onDismissRequest = { freeing = null },
    )
}

/** The `@domain` entry because of which [address] is not analyzed; null when it is on the list itself, or not at all. */
private fun ContactsUiState.ignoredDomain(address: String): String? =
    matchedIgnorePattern(address, ignorePatterns)?.takeIf { it != address.lowercase() }

private fun emptyText(state: ContactsUiState): Int = when {
    state.shown.text.isNotBlank() -> R.string.people_contacts_no_match
    state.shown.ignoredOnly -> R.string.people_contacts_no_ignored
    else -> R.string.people_contacts_empty
}

/** Order of the list, and "not analyzed" as a filter on top of it. */
@Composable
private fun SortButton(query: ContactQuery, onSelect: (ContactSort, Boolean) -> Unit) {
    val count = stringResource(R.string.people_sort_count)
    val recent = stringResource(R.string.people_sort_recent)
    val ignored = stringResource(R.string.people_not_analyzed)
    val entries =
        remember(query.sort, query.ignoredOnly, onSelect, count, recent, ignored) {
            listOf(
                DropdownEntry(
                    listOf(
                        DropdownItem(count, selected = query.sort == ContactSort.Count, onClick = {
                            onSelect(ContactSort.Count, query.ignoredOnly)
                        }),
                        DropdownItem(recent, selected = query.sort == ContactSort.Recent, onClick = {
                            onSelect(ContactSort.Recent, query.ignoredOnly)
                        }),
                    ),
                ),
                DropdownEntry(
                    listOf(DropdownItem(ignored, selected = query.ignoredOnly, onClick = { onSelect(query.sort, !query.ignoredOnly) })),
                ),
            )
        }
    GlassMenuButton(DamailIcons.Sort, stringResource(R.string.people_sort), entries, active = query.ignoredOnly)
}

private val RowAvatar = 40.dp
private val RowGap = 12.dp

/** Avatar, name and address; on the right the number or date the list is ordered by. */
@Composable
private fun ContactItem(contact: ContactRow, sort: ContactSort, divider: Boolean, onClick: () -> Unit) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .rowDivider(divider, start = PageMargin + RowAvatar + RowGap, end = PageMargin)
            .padding(horizontal = PageMargin, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SenderAvatar(contact.name ?: contact.displayName, contact.address, size = RowAvatar)
        Column(Modifier.weight(1f).padding(start = RowGap)) {
            Text(
                contact.displayName,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(contact.address, fontSize = 14.sp, lineHeight = 19.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
            Text(
                if (sort == ContactSort.Recent) Dates.short(contact.lastDate) else (contact.received + contact.sent).toString(),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = muted,
                maxLines = 1,
            )
            if (contact.ignored) {
                Text(stringResource(R.string.people_not_analyzed), fontSize = 13.sp, lineHeight = 18.sp, color = muted, maxLines = 1)
            }
        }
    }
}

/** The contact page of a sheet: who it is, round shortcuts, then the numbers and the switch. */
@Composable
private fun ContactCard(
    contact: ContactRow,
    coveredBy: String?,
    busy: Boolean,
    onWrite: () -> Unit,
    onOpenMail: () -> Unit,
    onEditAlias: () -> Unit,
    onSetIgnored: (Boolean) -> Unit,
) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        SenderAvatar(contact.name ?: contact.displayName, contact.address, Modifier.padding(top = 4.dp), size = 88.dp)
        Text(
            contact.displayName,
            Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp).semantics { heading() },
            fontSize = 26.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        // With a nickname as the name, the sender's own name stays visible next to the address.
        Text(
            if (contact.alias != null && contact.name != null) "${contact.name} · ${contact.address}" else contact.address,
            Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = muted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.padding(top = 18.dp, bottom = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundAction(DamailIcons.Edit, stringResource(R.string.people_write), onWrite)
            RoundAction(DamailIcons.Mail, stringResource(R.string.people_their_mail), onOpenMail)
            RoundAction(DamailIcons.Pencil, stringResource(R.string.people_alias), onEditAlias)
        }
        GroupCard {
            GroupRow(stringResource(R.string.people_contact_received), value = contact.received.toString())
            GroupRow(stringResource(R.string.people_contact_sent), value = contact.sent.toString())
            contact.lastDate?.let { GroupRow(stringResource(R.string.people_contact_last), value = Dates.short(it)) }
            GroupSwitchRow(
                title = stringResource(R.string.people_not_analyzed),
                checked = contact.ignored,
                onCheckedChange = onSetIgnored,
                // A domain entry covers many senders; say which one so switching it off is not a surprise.
                summary = coveredBy,
                enabled = !busy,
                divider = false,
            )
        }
    }
}

/** A round button with its label below, as on an iOS contact card. */
@Composable
private fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(groupColor()), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp), tint = MiuixTheme.colorScheme.primary)
        }
        Text(label, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Saving an empty name removes the alias. */
@Composable
private fun AliasDialog(contact: ContactRow?, text: String, onText: (String) -> Unit, onDismiss: () -> Unit, onSave: () -> Unit) {
    val shown = rememberLast(contact)
    AppAlert(
        show = contact != null,
        title = stringResource(R.string.people_alias),
        confirmText = stringResource(UiR.string.common_save),
        confirmEnabled = text.trim() != shown?.alias.orEmpty(),
        onConfirm = onSave,
        onDismissRequest = onDismiss,
    ) {
        AlertTextField(text, { onText(it.take(100)) }, shown?.let { it.name ?: it.address }.orEmpty())
    }
}

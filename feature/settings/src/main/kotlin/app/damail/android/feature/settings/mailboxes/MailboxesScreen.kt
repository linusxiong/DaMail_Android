package app.damail.android.feature.settings.mailboxes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupItem
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.component.glass.GlassGroupIcon
import app.damail.android.core.ui.component.groupColor
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.StatusColors
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.core.ui.util.webUrl
import app.damail.android.feature.settings.ExternalIcon
import app.damail.android.feature.settings.FirstCardGap
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.ToastEffect
import app.damail.android.feature.settings.endSpace
import app.damail.android.feature.settings.settingsRepository
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/** Web path of the page that adds, edits, orders and removes mailboxes (ADR 0006). */
private const val ACCOUNTS_WEB_PATH = "/settings/accounts"

/** Mailbox status: sync state, last error, last sync, unread, manual sync (one or all). */
@Composable
fun MailboxesScreen() {
    val vm = graphViewModel { MailboxesViewModel(it.settingsRepository(), it.liveEvents.events) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val accountsUrl = webUrl(ACCOUNTS_WEB_PATH)

    val notice = state.notice
    ToastEffect(
        when (notice) {
            MailboxNotice.SyncStarted -> stringResource(R.string.settings_sync_started)
            is MailboxNotice.Failed -> notice.error.userMessage()
            null -> null
        },
        vm::consumeNotice,
    )

    PageScaffold(
        title = stringResource(R.string.settings_mailboxes),
        onBack = rememberPop(),
        actions = {
            if (state.syncingAll) {
                Box(Modifier.size(width = 48.dp, height = 44.dp), contentAlignment = Alignment.Center) {
                    InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp)
                }
            } else {
                GlassGroupIcon(DamailIcons.Sync, contentDescription = stringResource(R.string.settings_sync_all), onClick = vm::syncAll)
            }
        },
    ) { padding ->
        val error = state.error
        when {
            state.loading && state.accounts.isEmpty() -> LoadingState(Modifier.padding(padding))

            error != null && state.accounts.isEmpty() -> ErrorState(error.userMessage(), vm::retry, Modifier.padding(padding))

            else ->
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    if (state.accounts.isEmpty()) {
                        item(key = "empty", contentType = "empty") {
                            SettingsCard(top = FirstCardGap) {
                                GroupRow(title = stringResource(R.string.settings_no_accounts), divider = false)
                            }
                        }
                    }
                    itemsIndexed(state.accounts, key = { _, account ->
                        account.id
                    }, contentType = { _, _ -> "account" }) { index, account ->
                        val first = index == 0
                        val last = index == state.accounts.lastIndex
                        GroupItem(first, last, Modifier.padding(top = if (first) FirstCardGap else 0.dp)) {
                            AccountRow(
                                account = account,
                                syncing = account.id in state.syncing || account.status == AccountStatus.Syncing,
                                onSync = { vm.sync(account.id) },
                                divider = !last,
                            )
                        }
                    }
                    item(key = "web", contentType = "card") {
                        SettingsCard {
                            GroupRow(
                                title = stringResource(R.string.settings_add_account),
                                titleColor = MiuixTheme.colorScheme.primary,
                                enabled = accountsUrl != null,
                                divider = false,
                                onClick = { accountsUrl?.let(context::openUrl) },
                                trailing = { ExternalIcon(stringResource(CoreR.string.common_open_web)) },
                            )
                        }
                    }
                    endSpace()
                }
        }
    }
}

private val AvatarSize = 40.dp

/** Avatar with a status dot, name, address, one line of state (the label in the color of the dot) and "sync now". */
@Composable
private fun AccountRow(account: AccountSummary, syncing: Boolean, onSync: () -> Unit, divider: Boolean) {
    val health = mailboxHealth(account.status, account.lastError)
    val statusColor = statusColor(health)
    val name = account.displayName?.takeIf { it.isNotBlank() } ?: account.name
    Row(
        Modifier
            .fillMaxWidth()
            .rowDivider(divider, start = GroupDefaults.Inset + AvatarSize + GroupDefaults.IconGap)
            .padding(start = GroupDefaults.Inset, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            SenderAvatar(name, account.email, size = AvatarSize)
            val card = groupColor()
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(card)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(statusColor),
            )
        }
        Column(
            Modifier.weight(1f).padding(start = GroupDefaults.IconGap),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(name, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (account.email != name) {
                Text(
                    account.email,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                statusLine(account, health, statusColor),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if ((health == MailboxHealth.Problem || health == MailboxHealth.Reconnecting) && !account.lastError.isNullOrBlank()) {
                Text(account.lastError.orEmpty(), fontSize = 13.sp, lineHeight = 18.sp, color = statusColor)
            }
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (syncing) {
                InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp)
            } else {
                IconButton(onClick = onSync, minWidth = 48.dp, minHeight = 48.dp) {
                    Icon(
                        DamailIcons.Sync,
                        contentDescription = stringResource(R.string.settings_sync_now),
                        modifier = Modifier.size(22.dp),
                        tint = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** "OK · Last sync 17:49 · 3 unread", the first part in [statusColor]. */
@Composable
private fun statusLine(account: AccountSummary, health: MailboxHealth, statusColor: Color): AnnotatedString {
    val label = statusLabel(account.status, health)
    val never = stringResource(R.string.settings_never)
    val lastSync = stringResource(R.string.settings_last_sync, Dates.short(account.lastSyncAt).ifEmpty { never })
    val unread =
        if (account.inboxUnread > 0) {
            pluralStringResource(R.plurals.settings_unread_count, account.inboxUnread, account.inboxUnread)
        } else {
            null
        }
    return buildAnnotatedString {
        if (label != null) {
            withStyle(SpanStyle(color = statusColor, fontWeight = FontWeight.Medium)) { append(label) }
            append(" · ")
        }
        append(listOfNotNull(lastSync, unread).joinToString(" · "))
    }
}

@Composable
private fun statusColor(health: MailboxHealth): Color = when (health) {
    MailboxHealth.Healthy -> StatusColors.success
    MailboxHealth.Working -> MiuixTheme.colorScheme.primary
    MailboxHealth.Reconnecting -> StatusColors.warning
    MailboxHealth.Problem -> MiuixTheme.colorScheme.error
    MailboxHealth.Disabled -> MiuixTheme.colorScheme.disabledOnSurface
    MailboxHealth.Unknown -> MiuixTheme.colorScheme.onSurfaceVariantSummary
}

/** The label follows the dot: an error text overrides a status that claims all is well. */
@Composable
private fun statusLabel(status: AccountStatus, health: MailboxHealth): String? = when {
    health == MailboxHealth.Problem -> stringResource(R.string.settings_status_error)

    else ->
        when (status) {
            AccountStatus.Idle -> stringResource(R.string.settings_status_idle)
            AccountStatus.Syncing -> stringResource(R.string.settings_status_syncing)
            AccountStatus.Connecting -> stringResource(R.string.settings_status_connecting)
            AccountStatus.Error -> stringResource(R.string.settings_status_error)
            AccountStatus.Disabled -> stringResource(R.string.settings_status_disabled)
            AccountStatus.Unknown -> null
        }
}

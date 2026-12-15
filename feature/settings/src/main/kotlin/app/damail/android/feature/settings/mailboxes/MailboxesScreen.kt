package app.damail.android.feature.settings.mailboxes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.model.AccountStatus
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.ui.component.ErrorState
import app.damail.android.core.ui.component.LoadingState
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.theme.StatusColors
import app.damail.android.core.ui.util.Dates
import app.damail.android.core.ui.util.openUrl
import app.damail.android.core.ui.util.userMessage
import app.damail.android.core.ui.util.webUrl
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.ToastEffect
import app.damail.android.feature.settings.settingsRepository
import top.yukonga.miuix.kmp.basic.BasicComponent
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
            IconButton(onClick = vm::syncAll, enabled = !state.syncingAll, modifier = Modifier.padding(end = 12.dp)) {
                if (state.syncingAll) {
                    InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp)
                } else {
                    Icon(DamailIcons.Sync, contentDescription = stringResource(R.string.settings_sync_all))
                }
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
                            SettingsCard {
                                BasicComponent(title = stringResource(R.string.settings_no_accounts))
                            }
                        }
                    }
                    items(state.accounts, key = { it.id }, contentType = { "account" }) { account ->
                        SettingsCard {
                            AccountRow(
                                account = account,
                                syncing = account.id in state.syncing || account.status == AccountStatus.Syncing,
                                onSync = { vm.sync(account.id) },
                            )
                        }
                    }
                    item(key = "web", contentType = "card") {
                        SettingsCard {
                            BasicComponent(
                                title = stringResource(R.string.settings_add_account),
                                summary = stringResource(CoreR.string.common_open_web),
                                startAction = { RowIcon(DamailIcons.Add) },
                                endActions = {
                                    Icon(
                                        DamailIcons.OpenInNew,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                },
                                enabled = accountsUrl != null,
                                onClick = { accountsUrl?.let(context::openUrl) },
                            )
                        }
                    }
                    item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
                }
        }
    }
}

@Composable
private fun AccountRow(account: AccountSummary, syncing: Boolean, onSync: () -> Unit) {
    val health = mailboxHealth(account.status, account.lastError)
    val statusColor = statusColor(health)
    val statusLabel = statusLabel(account.status, health)
    val unread = if (account.inboxUnread >
        0
    ) {
        pluralStringResource(R.plurals.settings_unread_count, account.inboxUnread, account.inboxUnread)
    } else {
        null
    }
    val never = stringResource(R.string.settings_never)
    val lastSync = stringResource(R.string.settings_last_sync, Dates.short(account.lastSyncAt).ifEmpty { never })
    BasicComponent(
        title = account.displayName?.takeIf { it.isNotBlank() } ?: account.name,
        summary = account.email,
        startAction = { Box(Modifier.size(10.dp).clip(CircleShape).background(statusColor)) },
        endActions = {
            if (syncing) {
                InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp, modifier = Modifier.padding(end = 4.dp))
            } else {
                IconButton(onClick = onSync) {
                    Icon(
                        DamailIcons.Sync,
                        contentDescription = stringResource(R.string.settings_sync_now),
                        tint = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        },
        bottomAction = {
            Column {
                Text(
                    listOfNotNull(statusLabel, lastSync, unread).joinToString(" · "),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                )
                if ((health == MailboxHealth.Problem || health == MailboxHealth.Reconnecting) && !account.lastError.isNullOrBlank()) {
                    Text(
                        account.lastError.orEmpty(),
                        color = statusColor,
                        fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                    )
                }
            }
        },
    )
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

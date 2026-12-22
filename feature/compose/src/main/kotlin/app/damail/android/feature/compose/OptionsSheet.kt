package app.damail.android.feature.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupItem
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.GroupSwitchRow
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val FOLLOW_UP_DAYS = listOf(null, 1, 3, 7, 14)

/** Behind "More" next to the send button: send later, follow-up, what goes along with the text, reject, delete. */
@Composable
internal fun OptionsSheet(
    show: Boolean,
    ready: ComposeUiState.Ready,
    vm: ComposeViewModel,
    onDismiss: () -> Unit,
    onSchedule: () -> Unit,
    onSource: (Boolean) -> Unit,
    onReject: () -> Unit,
    onDelete: () -> Unit,
) {
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(GroupDefaults.Gap)) {
            GroupCard {
                GroupRow(
                    stringResource(R.string.compose_schedule),
                    icon = DamailIcons.Schedule,
                    chevron = true,
                    enabled = !ready.uploading,
                    onClick = onSchedule,
                )
                GroupRow(stringResource(R.string.compose_follow_up), icon = DamailIcons.Notifications, divider = false)
                FollowUpChoice(ready.followUpDays, vm::setFollowUp)
            }
            GroupCard {
                if (ready.signature != null) {
                    GroupSwitchRow(stringResource(R.string.compose_include_signature), ready.includeSignature, vm::setIncludeSignature)
                }
                if (!ready.quoteText.isNullOrBlank()) {
                    val forward = ready.mode == ComposeMode.Forward
                    GroupSwitchRow(
                        stringResource(if (forward) R.string.compose_include_forward else R.string.compose_include_quote),
                        ready.includeQuote,
                        vm::setIncludeQuote,
                    )
                }
                GroupSwitchRow(stringResource(R.string.compose_html_source), ready.sourceView, onSource, divider = false)
            }
            GroupCard {
                val danger = MiuixTheme.colorScheme.error
                if (ready.status == DraftStatus.Pending) {
                    GroupRow(
                        stringResource(R.string.compose_reject),
                        icon = DamailIcons.Close,
                        iconTint = danger,
                        titleColor = danger,
                        onClick = onReject,
                    )
                }
                GroupRow(
                    stringResource(R.string.compose_delete_draft),
                    icon = DamailIcons.Delete,
                    iconTint = danger,
                    titleColor = danger,
                    divider = false,
                    onClick = onDelete,
                )
            }
        }
    }
}

/** Days without a reply after which the mail comes back, as pills under the row's title. */
@Composable
private fun FollowUpChoice(days: Int?, onPick: (Int?) -> Unit) {
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(start = GroupDefaults.IconDividerInset, end = GroupDefaults.Inset, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FOLLOW_UP_DAYS.forEach { choice ->
            val selected = choice == days
            Box(
                Modifier.selectable(selected, interactionSource = null, indication = null, role = Role.RadioButton) { onPick(choice) }
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (choice ==
                        null
                    ) {
                        stringResource(R.string.compose_follow_up_none)
                    } else {
                        pluralStringResource(R.plurals.compose_days, choice, choice)
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.primary.copy(alpha = 0.13f))
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Closing a mail with something in it: throw it away or keep it. It has been saved all along, so keeping is just leaving. */
@Composable
internal fun CloseSheet(show: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: () -> Unit) {
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        GroupCard {
            GroupRow(
                stringResource(R.string.compose_delete_draft),
                icon = DamailIcons.Delete,
                iconTint = MiuixTheme.colorScheme.error,
                titleColor = MiuixTheme.colorScheme.error,
                onClick = onDelete,
            )
            GroupRow(stringResource(R.string.compose_save_draft), icon = DamailIcons.Draft, divider = false, onClick = onSave)
        }
    }
}

/** Mailbox and sending alias in one list; the first entry of each mailbox is its main address. */
internal data class FromOption(val accountId: Long, val alias: String?, val email: String, val account: String)

@Composable
internal fun rememberFromOptions(ready: ComposeUiState.Ready): List<FromOption> =
    remember(ready.accounts, ready.accountId, ready.fromAddress) { fromOptions(ready.accounts, ready.accountId, ready.fromAddress) }

internal fun ComposeUiState.Ready.sendsFrom(option: FromOption): Boolean =
    option.accountId == accountId && option.alias.equals(fromAddress, ignoreCase = true)

private fun fromOptions(accounts: List<AccountSummary>, accountId: Long, fromAddress: String?): List<FromOption> {
    val list = accounts
        .filter { it.enabled || it.id == accountId }
        .flatMap { account ->
            listOf(FromOption(account.id, null, account.email, account.name)) +
                account.aliases.map { FromOption(account.id, it.email, it.email, account.name) }
        }
    val present = list.any { it.accountId == accountId && it.alias.equals(fromAddress, ignoreCase = true) }
    // An alias that was removed from the mailbox settings is still shown, so the user sees why sending is refused.
    return if (present || fromAddress == null) list else list + FromOption(accountId, fromAddress, fromAddress, "")
}

@Composable
internal fun FromSheet(show: Boolean, ready: ComposeUiState.Ready, onDismiss: () -> Unit, onPick: (FromOption) -> Unit) {
    val options = rememberFromOptions(ready)
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            itemsIndexed(options, key = { index, _ -> index }) { index, option ->
                GroupItem(first = index == 0, last = index == options.lastIndex) {
                    GroupRow(
                        option.email,
                        summary = option.account.takeIf { it.isNotBlank() && !it.equals(option.email, ignoreCase = true) },
                        divider = index != options.lastIndex,
                        onClick = { onPick(option) },
                        trailing = {
                            if (ready.sendsFrom(option)) {
                                Icon(
                                    DamailIcons.Check,
                                    null,
                                    Modifier.padding(start = 12.dp).widthIn(max = 24.dp),
                                    MiuixTheme.colorScheme.primary,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

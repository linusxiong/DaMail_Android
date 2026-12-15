package app.damail.android.feature.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.damail.android.core.model.AccountSummary
import app.damail.android.core.model.ComposeMode
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.util.userMessage
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

private val CardPadding = PaddingValues(0.dp)
private val FOLLOW_UP_DAYS = listOf(1, 3, 7, 14)

/** Everything inside the page: notices, header fields, body, attachments, options. */
@Composable
internal fun ComposeForm(
    ready: ComposeUiState.Ready,
    vm: ComposeViewModel,
    padding: PaddingValues,
    onDelete: () -> Unit,
    onReject: () -> Unit,
    onOpenThread: (String) -> Unit,
    onSchedule: () -> Unit = {},
) {
    val editable = ready.editable
    val editor = rememberBodyEditor(ready, vm)
    val subject = rememberTextFieldState(ready.initialSubject)
    LaunchedEffect(subject) { snapshotFlow { subject.text.toString() }.collect(vm::onSubject) }

    // Whatever was typed since the last pause is reported when the app goes to the background and when the
    // screen is left, so a quick back press or a killed process does not lose the last words.
    val sourceView by rememberUpdatedState(ready.sourceView)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        editor.push(sourceView)
        vm.flushNow()
    }
    DisposableEffect(vm) {
        onDispose {
            // A rebuilt form (server copy reloaded) must not push its stale text over the new copy.
            if ((vm.state.value as? ComposeUiState.Ready)?.generation == ready.generation) {
                editor.push(sourceView)
                vm.flushNow()
            }
        }
    }

    var bodyFocused by remember { mutableStateOf(false) }
    var showLink by rememberSaveable { mutableStateOf(false) }
    var showSwitchToRich by rememberSaveable { mutableStateOf(false) }

    // The page padding goes inside the scroller (its top: the form scrolls behind the top bar), not around it.
    Column(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()).consumeWindowInsets(padding).imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = padding.calculateTopPadding())) {
            Notices(ready, vm)
            if (!editable && ready.send !is SendPhase.Queued) StatusCard(ready, onCancel = vm::cancelQueued, onOpenThread = onOpenThread)
            HeaderCard(ready, vm, subject)
            BodyCard(ready, editor, editable, onFocus = { bodyFocused = it })
            Attachments(ready, vm)
            if (editable) {
                OptionsCard(
                    ready = ready,
                    vm = vm,
                    onSchedule = onSchedule,
                    onSource = { source ->
                        if (source) {
                            editor.toSource()
                            vm.setSourceView(true)
                        } else {
                            showSwitchToRich = true
                        }
                    },
                )
            }
            Actions(ready, onDelete, onReject)
            Spacer(Modifier.height(24.dp))
        }
        (ready.send as? SendPhase.Queued)?.let { phase -> UndoBar(phase, onUndo = vm::cancelQueued, onFinish = vm::finish) }
        if (editable && !ready.sourceView && bodyFocused) FormatToolbar(editor.rich, onLink = { showLink = true })
    }

    LinkDialog(show = showLink, rich = editor.rich, onDismiss = { showLink = false })
    SwitchToRichDialog(
        show = showSwitchToRich,
        onDismiss = { showSwitchToRich = false },
        onConfirm = {
            showSwitchToRich = false
            editor.toRich()
            vm.setSourceView(false)
        },
    )
}

@Composable
private fun Notices(ready: ComposeUiState.Ready, vm: ComposeViewModel) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ready.message?.let { message ->
            Text(
                message.text(),
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().clickable(onClick = vm::dismissMessage).padding(vertical = 8.dp),
            )
        }
        (ready.save as? SaveState.Failed)?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.compose_save_failed), color = MiuixTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(text = stringResource(CoreR.string.common_retry), onClick = vm::retrySave)
            }
        }
        if (ready.status == DraftStatus.Pending) {
            Text(
                listOfNotNull(sourceLabel(ready.source), ready.note?.takeIf { it.isNotBlank() }).joinToString(" · "),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
        if (ready.status == DraftStatus.Failed || ready.status == DraftStatus.Rejected) {
            ready.failure?.takeIf {
                it.isNotBlank()
            }?.let { Text(it, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
        }
    }
}

@Composable
private fun sourceLabel(source: String): String = stringResource(
    when (source) {
        "api" -> R.string.compose_source_api
        "mcp" -> R.string.compose_source_mcp
        "rule" -> R.string.compose_source_rule
        "assistant" -> R.string.compose_source_assistant
        else -> R.string.compose_source_web
    },
)

@Composable
private fun ComposeMessage.text(): String = when (this) {
    ComposeMessage.NeedRecipients -> stringResource(R.string.compose_need_recipients)
    ComposeMessage.EmptyMail -> stringResource(R.string.compose_empty_mail)
    ComposeMessage.DraftChanged -> stringResource(R.string.compose_draft_changed)
    is ComposeMessage.Error -> cause.userMessage()
}

@Composable
private fun HeaderCard(ready: ComposeUiState.Ready, vm: ComposeViewModel, subject: androidx.compose.foundation.text.input.TextFieldState) {
    val editable = ready.editable
    var showCc by rememberSaveable { mutableStateOf(ready.cc.isNotEmpty()) }
    var showBcc by rememberSaveable { mutableStateOf(ready.bcc.isNotEmpty()) }
    val suggest: suspend (String) -> List<app.damail.android.core.model.Address> = remember(vm) { { q -> vm.contacts(q) } }
    Card(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), insideMargin = CardPadding) {
        FromRow(ready, vm)
        if (editable) {
            HorizontalDivider()
            RecipientRow(
                label = stringResource(R.string.compose_to),
                recipients = ready.to,
                onChange = { vm.setRecipients(RecipientField.To, it) },
                suggest = suggest,
                // CompactAction pads itself by 6 dp, the same as the label's top offset; an extra top padding here
                // pushed Cc/Bcc 6 dp below the "To" label.
                trailing = {
                    Row {
                        if (!showCc) CompactAction(stringResource(R.string.compose_cc)) { showCc = true }
                        if (!showBcc) CompactAction(stringResource(R.string.compose_bcc)) { showBcc = true }
                    }
                },
            )
            if (showCc) {
                HorizontalDivider()
                RecipientRow(stringResource(R.string.compose_cc), ready.cc, { vm.setRecipients(RecipientField.Cc, it) }, suggest)
            }
            if (showBcc) {
                HorizontalDivider()
                RecipientRow(stringResource(R.string.compose_bcc), ready.bcc, { vm.setRecipients(RecipientField.Bcc, it) }, suggest)
            }
        } else {
            RecipientSummary(stringResource(R.string.compose_to), ready.to)
            RecipientSummary(stringResource(R.string.compose_cc), ready.cc)
            RecipientSummary(stringResource(R.string.compose_bcc), ready.bcc)
        }
    }
    TextField(
        state = subject,
        label = stringResource(R.string.compose_subject),
        useLabelAsPlaceholder = true,
        readOnly = !editable,
        lineLimits = TextFieldLineLimits.SingleLine,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Small text action beside a field (Cc, Bcc). */
@Composable
private fun CompactAction(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = MiuixTheme.colorScheme.primary,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/** Mailbox and sending alias in one list; the first entry of each mailbox is its main address. */
private data class FromOption(val accountId: Long, val alias: String?, val email: String, val account: String)

@Composable
private fun FromRow(ready: ComposeUiState.Ready, vm: ComposeViewModel) {
    val options =
        remember(ready.accounts, ready.accountId, ready.fromAddress) { fromOptions(ready.accounts, ready.accountId, ready.fromAddress) }
    val selected = options.indexOfFirst { it.accountId == ready.accountId && it.alias.equals(ready.fromAddress, ignoreCase = true) }
    val entry = remember(options, selected, vm) {
        DropdownEntry(
            options.mapIndexed { index, option ->
                DropdownItem(
                    text = option.email,
                    summary = option.account.takeIf { it.isNotBlank() && !it.equals(option.email, ignoreCase = true) },
                    selected = index == selected,
                    onClick = { vm.setFrom(option.accountId, option.alias) },
                )
            },
        )
    }
    if (ready.editable && options.size > 1) {
        OverlayDropdownPreference(entry = entry, title = stringResource(R.string.compose_from))
    } else {
        BasicComponent(
            title = stringResource(R.string.compose_from),
            summary =
            options.getOrNull(selected)?.email ?: ready.fromAddress.orEmpty(),
        )
    }
}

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
private fun BodyCard(ready: ComposeUiState.Ready, editor: BodyEditor, editable: Boolean, onFocus: (Boolean) -> Unit) {
    Card(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), insideMargin = CardPadding) {
        if (ready.sourceView) SourceBody(editor, editable) else RichBody(editor, editable, onFocus)
    }
}

@Composable
private fun Attachments(ready: ComposeUiState.Ready, vm: ComposeViewModel) {
    if (ready.attachments.isEmpty() && ready.uploads.isEmpty()) return
    Card(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), insideMargin = CardPadding) {
        ready.attachments.forEach { attachment ->
            AttachmentRow(attachment, ready.editable, onRemove = { vm.removeAttachment(attachment.path) })
        }
        ready.uploads.forEach { item -> UploadRow(item, onDismiss = { vm.dismissUpload(item.id) }) }
    }
}

@Composable
private fun OptionsCard(ready: ComposeUiState.Ready, vm: ComposeViewModel, onSchedule: () -> Unit, onSource: (Boolean) -> Unit) {
    var quoteOpen by rememberSaveable { mutableStateOf(false) }
    val forward = ready.mode == ComposeMode.Forward
    val dayLabels = FOLLOW_UP_DAYS.map { pluralStringResource(R.plurals.compose_days, it, it) }
    val followItems = listOf(stringResource(R.string.compose_follow_up_none)) + dayLabels
    val followIndex = FOLLOW_UP_DAYS.indexOf(ready.followUpDays).let { if (it < 0) 0 else it + 1 }
    Card(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), insideMargin = CardPadding) {
        // Scheduling lives here, not in the top bar: three icons there left the title about three letters of room.
        ArrowPreference(title = stringResource(R.string.compose_schedule), enabled = !ready.uploading, onClick = onSchedule)
        ready.signature?.let { signature ->
            val preview = remember(signature) { HtmlText.toPlain(signature) }
            SwitchPreference(
                checked = ready.includeSignature,
                onCheckedChange = vm::setIncludeSignature,
                title = stringResource(R.string.compose_include_signature),
                summary = preview.takeIf { ready.includeSignature && it.isNotBlank() },
            )
        }
        ready.quoteText?.takeIf { it.isNotBlank() }?.let { quote ->
            SwitchPreference(
                checked = ready.includeQuote,
                onCheckedChange = vm::setIncludeQuote,
                title = stringResource(if (forward) R.string.compose_include_forward else R.string.compose_include_quote),
            )
            ArrowPreference(
                title = stringResource(if (forward) R.string.compose_view_forward else R.string.compose_view_quote),
                onClick = { quoteOpen = !quoteOpen },
            )
            if (quoteOpen) {
                Text(
                    quote,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
                )
            }
        }
        SwitchPreference(checked = ready.sourceView, onCheckedChange = onSource, title = stringResource(R.string.compose_html_source))
        OverlayDropdownPreference(
            items = followItems,
            selectedIndex = followIndex,
            title = stringResource(R.string.compose_follow_up),
            onSelectedIndexChange = { index -> vm.setFollowUp(FOLLOW_UP_DAYS.getOrNull(index - 1)) },
        )
    }
}

@Composable
private fun Actions(ready: ComposeUiState.Ready, onDelete: () -> Unit, onReject: () -> Unit) {
    val removable = ready.status != DraftStatus.Queued && ready.status != DraftStatus.Sending
    if (!removable && ready.status != DraftStatus.Pending) return
    Card(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), insideMargin = CardPadding) {
        val destructive = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error)
        if (ready.status == DraftStatus.Pending && ready.editable) {
            ArrowPreference(title = stringResource(R.string.compose_reject), titleColor = destructive, onClick = onReject)
        }
        if (removable) {
            ArrowPreference(
                title = stringResource(
                    if (ready.status ==
                        DraftStatus.Sent
                    ) {
                        R.string.compose_delete_record
                    } else {
                        R.string.compose_delete_draft
                    },
                ),
                titleColor = destructive,
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun SwitchToRichDialog(show: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    OverlayDialog(
        show = show,
        title = stringResource(R.string.compose_switch_rich_title),
        summary = stringResource(R.string.compose_switch_rich_message),
        onDismissRequest = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(text = stringResource(CoreR.string.common_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = stringResource(CoreR.string.common_confirm),
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

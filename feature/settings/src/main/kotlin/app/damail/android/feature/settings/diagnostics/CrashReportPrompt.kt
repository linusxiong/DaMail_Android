package app.damail.android.feature.settings.diagnostics

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.crash.CrashReport
import app.damail.android.core.crash.CrashReporter
import app.damail.android.core.crash.UploadResult
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.RoundCheck
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.settings.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val PROMPT_DELAY_MILLIS = 1_000L
private const val REPORT_MAX_HEIGHT_DP = 240

/**
 * After a crash, once the user is in the app (it sits in `MainScreen`, so never during the setup
 * wizard): one dialog that asks whether to send the report. The report can be read first; nothing is
 * sent until Send is pressed, unless the user once chose "Always". Closing the dialog without an
 * answer asks again next time.
 */
@Composable
fun CrashReportPrompt() {
    val graph = LocalAppGraph.current
    val reporter = remember(graph) { graph.crashReporter() }
    val waiting by reporter.prompt.collectAsStateWithLifecycle(null)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var ready by remember { mutableStateOf(false) }
    var dismissed by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        delay(PROMPT_DELAY_MILLIS)
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        ready = true
    }
    val report = waiting?.takeIf { ready && it.id != dismissed }
    if (report != null) CrashPromptDialog(reporter, report, onDismiss = { dismissed = report.id })
}

@Composable
private fun CrashPromptDialog(reporter: CrashReporter, report: CrashReport, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // The app's scope, not the composition's: answering closes this dialog at once, and leaving
    // the composition would cancel the upload that has just been agreed to.
    val appScope = LocalAppGraph.current.appScope
    var expanded by rememberSaveable { mutableStateOf(false) }
    var remember by rememberSaveable { mutableStateOf(false) }
    // Redaction and formatting of a big trace happen off the main thread, and only if the user looks.
    val text by produceState("", report.id, expanded) {
        value = if (expanded) withContext(Dispatchers.Default) { reporter.text(report) } else ""
    }

    fun answer(send: Boolean) {
        val choice = remember
        appScope.launch {
            val result = reporter.answerPrompt(send = send, remember = choice)
            if (result != null) {
                val message = if (result is UploadResult.Sent) R.string.settings_diag_send_ok else R.string.settings_diag_send_failed
                withContext(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
            }
        }
    }

    AppAlert(
        show = true,
        title = stringResource(R.string.settings_crash_title),
        confirmText = stringResource(R.string.settings_diag_send),
        onConfirm = { answer(send = true) },
        dismissText = stringResource(R.string.settings_crash_dont_send),
        onDismiss = { answer(send = false) },
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.secondaryContainerVariant),
        ) {
            AlertRow(
                Modifier.clickable(role = Role.Button) { expanded = !expanded }.rowDivider(start = 14.dp, end = 14.dp),
                title = stringResource(R.string.settings_crash_view),
            ) {
                Icon(
                    if (expanded) DamailIcons.ExpandLess else DamailIcons.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
            if (expanded) {
                Text(
                    text = text,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = REPORT_MAX_HEIGHT_DP.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            AlertRow(
                Modifier.toggleable(value = remember, role = Role.Checkbox) { remember = it },
                title = stringResource(R.string.settings_crash_remember),
            ) {
                RoundCheck(remember)
            }
        }
    }
}

/** A compact row inside the alert: a label and one icon at the end. [modifier] makes it a button or a checkbox. */
@Composable
private fun AlertRow(modifier: Modifier, title: String, icon: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), fontSize = 16.sp, lineHeight = 21.sp)
        icon()
    }
}

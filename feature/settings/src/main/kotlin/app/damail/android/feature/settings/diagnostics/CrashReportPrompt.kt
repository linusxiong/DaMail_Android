package app.damail.android.feature.settings.diagnostics

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.settings.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.CheckboxPreference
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

    OverlayDialog(show = true, title = stringResource(R.string.settings_crash_title), onDismissRequest = onDismiss) {
        Column {
            BasicComponent(
                title = stringResource(R.string.settings_crash_view),
                endActions = { Icon(if (expanded) DamailIcons.ExpandLess else DamailIcons.ExpandMore, contentDescription = null) },
                onClick = { expanded = !expanded },
            )
            if (expanded) {
                Text(
                    text = text,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = REPORT_MAX_HEIGHT_DP.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            CheckboxPreference(title = stringResource(R.string.settings_crash_remember), checked = remember, onCheckedChange = {
                remember =
                    it
            })
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                TextButton(text = stringResource(R.string.settings_crash_dont_send), onClick = {
                    answer(send = false)
                }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(R.string.settings_diag_send),
                    onClick = { answer(send = true) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

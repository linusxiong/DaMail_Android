package app.damail.android.feature.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.component.PageMargin
import app.damail.android.core.ui.component.glass.GlassDefaults
import app.damail.android.core.ui.component.glass.glass
import app.damail.android.core.ui.component.rowDivider
import app.damail.android.core.ui.util.Dates
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Glass capsule at the bottom right after a send was accepted. For a normal send it counts down the server's undo
 * window and offers Undo; the screen closes when it is over. A scheduled send only confirms the time (and can
 * be cancelled) for a few seconds, the outbox keeps the cancel button afterwards.
 */
@Composable
internal fun UndoBar(phase: SendPhase.Queued, onUndo: () -> Unit, onFinish: () -> Unit, modifier: Modifier = Modifier) {
    var left by remember(phase) { mutableIntStateOf(phase.undoSeconds) }
    val finish by rememberUpdatedState(onFinish)
    LaunchedEffect(phase) {
        if (phase.scheduled) {
            delay(SCHEDULED_LINGER_MS)
        } else {
            while (left > 0) {
                delay(1_000)
                left--
            }
        }
        finish()
    }
    Row(
        modifier.fillMaxWidth().glass().heightIn(min = GlassDefaults.ToolbarButton).padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (phase.scheduled) {
                stringResource(R.string.compose_scheduled_for, Dates.full(phase.sendAt))
            } else {
                stringResource(R.string.compose_sending_in, left)
            },
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            fontSize = 16.sp,
            lineHeight = 22.sp,
        )
        TextAction(stringResource(if (phase.scheduled) R.string.compose_cancel_schedule else R.string.compose_undo), onUndo)
    }
}

/** The state of a mail that can no longer be edited, as the first line under the title: waiting to go out, going out, or sent. */
@Composable
internal fun StatusRow(ready: ComposeUiState.Ready, onCancel: () -> Unit, onOpenThread: (String) -> Unit) {
    val scheduled = remember(ready.sendAt) { isScheduled(ready.sendAt) }
    val text = when (ready.status) {
        DraftStatus.Queued ->
            if (scheduled) {
                stringResource(
                    R.string.compose_will_send_at,
                    Dates.full(ready.sendAt),
                )
            } else {
                stringResource(R.string.compose_sending_soon)
            }

        DraftStatus.Sending -> stringResource(R.string.compose_sending_now)

        DraftStatus.Sent -> stringResource(R.string.compose_sent_on, Dates.full(ready.sentAt ?: ready.sendAt))

        else -> return
    }
    Row(
        Modifier.fillMaxWidth().rowDivider(start = PageMargin, end = 0.dp).heightIn(min = 48.dp).padding(start = PageMargin, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, modifier = Modifier.weight(1f).padding(vertical = 12.dp), fontSize = 16.sp, lineHeight = 22.sp)
        when {
            ready.status == DraftStatus.Queued ->
                TextAction(stringResource(if (scheduled) R.string.compose_cancel_schedule else R.string.compose_undo_send), onCancel)

            ready.status == DraftStatus.Sent && ready.threadId != null ->
                TextAction(stringResource(R.string.compose_view_thread)) { onOpenThread(ready.threadId) }
        }
    }
    if (ready.status == DraftStatus.Sending) {
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp))
    }
}

/** A blue word that does something, with a full-size touch target. */
@Composable
internal fun TextAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.primary, maxLines = 1)
    }
}

private const val SCHEDULED_LINGER_MS = 5_000L

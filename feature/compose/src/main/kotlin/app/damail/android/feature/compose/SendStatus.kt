package app.damail.android.feature.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.DraftStatus
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.util.Dates
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Shown at the bottom right after a send was accepted. For a normal send it counts down the server's undo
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
    Card(modifier.fillMaxWidth().padding(12.dp)) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                if (phase.scheduled) {
                    stringResource(
                        R.string.compose_scheduled_for,
                        Dates.full(phase.sendAt),
                    )
                } else {
                    stringResource(R.string.compose_sending_in, left)
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = stringResource(if (phase.scheduled) R.string.compose_cancel_schedule else R.string.compose_undo),
                onClick = onUndo,
            )
        }
    }
}

/** The current state of a mail that can no longer be edited: waiting to go out, going out, or sent. */
@Composable
internal fun StatusCard(ready: ComposeUiState.Ready, onCancel: () -> Unit, modifier: Modifier = Modifier) {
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
    val navigator = LocalNavigator.current
    Card(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            when {
                ready.status == DraftStatus.Queued ->
                    TextButton(
                        text = stringResource(if (scheduled) R.string.compose_cancel_schedule else R.string.compose_undo_send),
                        onClick = onCancel,
                    )

                ready.status == DraftStatus.Sent && ready.threadId != null ->
                    TextButton(text = stringResource(R.string.compose_view_thread), onClick = {
                        navigator.push(Route.Thread(ready.threadId))
                    })
            }
        }
        if (ready.status ==
            DraftStatus.Sending
        ) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp))
        }
        ready.failure?.takeIf { ready.status == DraftStatus.Sent }?.let {
            Text(it, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
        }
    }
}

private const val SCHEDULED_LINGER_MS = 5_000L

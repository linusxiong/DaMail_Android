package app.damail.android.feature.mail.component

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.damail.android.core.ui.util.userMessage
import app.damail.android.feature.mail.R
import app.damail.android.feature.mail.list.ListEvent
import kotlinx.coroutines.flow.Flow

/** Shows one-shot list events (failed action, sync started, …) as toasts. */
@Composable
internal fun EventToasts(events: Flow<ListEvent>) {
    var event by remember { mutableStateOf<ListEvent?>(null) }
    LaunchedEffect(events) { events.collect { event = it } }
    event?.let { current ->
        val text = current.text()
        val context = LocalContext.current
        LaunchedEffect(current) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            event = null
        }
    }
}

@Composable
private fun ListEvent.text(): String = when (this) {
    is ListEvent.Failed -> error.userMessage()

    ListEvent.SyncStarted -> stringResource(R.string.mail_sync_started)

    is ListEvent.MarkedRead -> if (count ==
        0
    ) {
        stringResource(R.string.mail_marked_read_none)
    } else {
        pluralStringResource(R.plurals.mail_marked_read, count, count)
    }
}

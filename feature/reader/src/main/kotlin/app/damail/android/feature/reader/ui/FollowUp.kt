package app.damail.android.feature.reader.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class FollowUpActions(val remindIn: (days: Long) -> Unit, val stopWaiting: () -> Unit, val clear: () -> Unit)

private val REMINDER_DAYS = listOf(1L, 3L, 7L, 14L)

/** Reminder for a message the user sent: pick a delay, see when it fires, stop waiting or cancel. */
@Composable
internal fun FollowUpControl(followUp: FollowUpBrief?, actions: FollowUpActions, modifier: Modifier = Modifier) {
    when (followUp?.status) {
        FollowUpStatus.Replied -> Tag(
            stringResource(R.string.reader_follow_up_replied),
            Color(0xFF52C41A),
            modifier,
            icon = DamailIcons.Check,
        )

        FollowUpStatus.Done -> CompactButton(stringResource(R.string.reader_follow_up_done), actions.clear, modifier)

        else -> ReminderMenu(followUp, actions, modifier)
    }
}

@Composable
private fun ReminderMenu(followUp: FollowUpBrief?, actions: FollowUpActions, modifier: Modifier) {
    val due = followUp?.status == FollowUpStatus.Due
    val active = followUp != null
    val labels =
        listOf(
            stringResource(R.string.reader_follow_up_1d),
            stringResource(R.string.reader_follow_up_3d),
            stringResource(R.string.reader_follow_up_7d),
            stringResource(R.string.reader_follow_up_14d),
        )
    val stopLabel = stringResource(R.string.reader_follow_up_no_need)
    val doneLabel = stringResource(R.string.reader_follow_up_mark_done)
    val cancelLabel = stringResource(R.string.reader_follow_up_cancel)
    val entries =
        remember(followUp, actions, labels) {
            val presets = REMINDER_DAYS.mapIndexed { i, days -> DropdownItem(text = labels[i], onClick = { actions.remindIn(days) }) }
            val rest =
                buildList {
                    if (due) add(DropdownItem(text = doneLabel, onClick = actions.stopWaiting))
                    if (active) {
                        add(
                            DropdownItem(text = cancelLabel, onClick = actions.clear),
                        )
                    } else {
                        add(DropdownItem(text = stopLabel, onClick = actions.stopWaiting))
                    }
                }
            listOf(DropdownEntry(presets), DropdownEntry(rest))
        }
    val label =
        when {
            due -> stringResource(R.string.reader_follow_up_due)

            followUp?.dueAt != null -> stringResource(
                R.string.reader_follow_up_remind_at,
                remember(followUp.dueAt) {
                    Dates.full(followUp.dueAt)
                },
            )

            else -> stringResource(R.string.reader_follow_up)
        }
    val tint = if (due) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantActions
    OverlayIconDropdownMenu(entries = entries, modifier = modifier, minWidth = 0.dp, minHeight = 32.dp, cornerRadius = 10.dp) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(DamailIcons.Notifications, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp).padding(end = 4.dp))
            Text(label, fontSize = 13.sp, color = tint)
        }
    }
}

package app.damail.android.feature.reader.ui

import app.damail.android.core.ui.component.SheetHeader
import app.damail.android.core.ui.component.sheetMaxHeight
import app.damail.android.core.ui.component.softEdges
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.model.MessageDetail
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.SenderAvatar
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.reader.FollowUpTime
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the reminder sheet can do; each closes it. */
internal class FollowUpActions(
    val remindIn: (days: Long) -> Unit,
    val remindAt: (Instant) -> Unit,
    val stopWaiting: () -> Unit,
    val clear: () -> Unit,
)

/**
 * Reminder for a message the user sent, if nobody answers: a delay, or a date on wheels that open in place; and the way
 * out of one that is set. The line under the name says when the current one fires.
 */
@Composable
internal fun FollowUpSheet(show: Boolean, message: MessageDetail, now: Instant, actions: FollowUpActions, onDismiss: () -> Unit) {
    val followUp = message.followUp
    val active = followUp?.status == FollowUpStatus.Open || followUp?.status == FollowUpStatus.Due
    var picking by remember { mutableStateOf(false) }
    val act = { action: () -> Unit ->
        onDismiss()
        action()
    }
    AppBottomSheet(show = show, onDismissRequest = onDismiss) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().heightIn(max = sheetMaxHeight())) {
            SheetHeader(
                avatar = { SenderAvatar(message.from.name, message.from.address, size = 44.dp) },
                title = stringResource(R.string.reader_follow_up_pick_title),
                subtitle = followUp?.let { followUpLine(it) }.orEmpty(),
                onDismiss = onDismiss,
            )
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).softEdges(scroll).verticalScroll(scroll)) {
                if (followUp?.status != FollowUpStatus.Done) {
                    GroupCard(Modifier.padding(top = 16.dp)) {
                        val presets =
                            listOf(
                                R.string.reader_follow_up_1d,
                                R.string.reader_follow_up_3d,
                                R.string.reader_follow_up_7d,
                                R.string.reader_follow_up_14d,
                            )
                        presets.forEachIndexed { index, label ->
                            PanelRow(stringResource(label), DamailIcons.Schedule, onClick = {
                                act { actions.remindIn(REMINDER_DAYS[index]) }
                            })
                        }
                        PanelRow(
                            stringResource(R.string.reader_follow_up_pick),
                            DamailIcons.Calendar,
                            divider = picking,
                            onClick = { picking = !picking },
                        )
                        if (picking) {
                            val current =
                                remember(followUp?.dueAt) { followUp?.dueAt?.let { runCatching { Instant.parse(it) }.getOrNull() } }
                            ReminderWheels(current, now, onPick = { at -> act { actions.remindAt(at) } })
                        }
                    }
                }
                GroupCard(Modifier.padding(top = 16.dp)) {
                    if (followUp?.status == FollowUpStatus.Due) {
                        PanelRow(stringResource(R.string.reader_follow_up_mark_done), DamailIcons.Check, onClick = {
                            act(actions.stopWaiting)
                        })
                    }
                    when {
                        active ->
                            PanelRow(
                                stringResource(R.string.reader_follow_up_cancel),
                                DamailIcons.Close,
                                divider = false,
                                onClick = { act(actions.clear) },
                            )

                        followUp?.status == FollowUpStatus.Done ->
                            PanelRow(
                                stringResource(R.string.reader_follow_up_resume),
                                DamailIcons.Undo,
                                divider = false,
                                onClick = { act(actions.clear) },
                            )

                        else ->
                            PanelRow(
                                stringResource(R.string.reader_follow_up_no_need),
                                DamailIcons.Check,
                                divider = false,
                                onClick = { act(actions.stopWaiting) },
                            )
                    }
                }
            }
        }
    }
}

private val REMINDER_DAYS = listOf(1L, 3L, 7L, 14L)

@Composable
private fun followUpLine(followUp: FollowUpBrief): String = when (followUp.status) {
    FollowUpStatus.Due -> stringResource(R.string.reader_follow_up_due)

    FollowUpStatus.Replied -> stringResource(R.string.reader_follow_up_replied)

    FollowUpStatus.Done -> stringResource(R.string.reader_follow_up_done)

    FollowUpStatus.Open -> followUp.dueAt?.let { at ->
        stringResource(R.string.reader_follow_up_remind_at, remember(at) { Dates.full(at) })
    }.orEmpty()
}

/**
 * Date and time for a reminder: a day wheel (today to a year ahead), hour and minute wheels, and a button to set it.
 * miuix 0.9.4 has no date or time picker; its [NumberPicker] is the same wheel the platform pickers use. The button
 * is off while the wheels show a moment the server would refuse (already past, or less than a few minutes ahead).
 */
@Composable
private fun ReminderWheels(current: Instant?, now: Instant, onPick: (Instant) -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val start = remember(current, now, zone) { FollowUpTime.toWheels(FollowUpTime.initial(current, now, zone), today) }
    var day by remember { mutableIntStateOf(start.dayOffset) }
    var hour by remember { mutableIntStateOf(start.hour) }
    var slot by remember { mutableIntStateOf(start.minuteSlot) }
    val at = FollowUpTime.toInstant(FollowUpTime.Wheels(day, hour, slot), today, zone)
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { dayFormatter(locale) }
    val wheelStyle = MiuixTheme.textStyles.body1
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 14.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NumberPicker(
                value = day,
                onValueChange = { day = it },
                range = 0..FollowUpTime.MAX_DAY_OFFSET,
                label = { dayLabel(today.plusDays(it.toLong()), formatter) },
                textStyle = wheelStyle,
                itemHeight = WheelItemHeight,
                modifier = Modifier.weight(DAY_WEIGHT),
            )
            NumberPicker(
                value = hour,
                onValueChange = { hour = it },
                range = 0..HOURS_LAST,
                label = { "%02d".format(it) },
                wrapAround = true,
                textStyle = wheelStyle,
                itemHeight = WheelItemHeight,
                modifier = Modifier.weight(1f),
            )
            Text(":")
            NumberPicker(
                value = slot,
                onValueChange = { slot = it },
                range = 0 until FollowUpTime.MINUTE_SLOTS,
                label = { "%02d".format(it * FollowUpTime.MINUTE_STEP) },
                wrapAround = true,
                textStyle = wheelStyle,
                itemHeight = WheelItemHeight,
                modifier = Modifier.weight(1f),
            )
        }
        TextButton(
            text = stringResource(R.string.reader_follow_up_set_action),
            onClick = { onPick(at) },
            enabled = FollowUpTime.isValid(at, now),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            colors = ButtonDefaults.textButtonColorsPrimary(),
        )
    }
}

private const val DAY_WEIGHT = 2.2f
private val WheelItemHeight = 40.dp
private const val HOURS_LAST = 23

/** `Mon, Dec 15` / `12月15日周一`: the locale's own short weekday-month-day pattern. */
private fun dayFormatter(locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMEd"), locale)

private fun dayLabel(date: LocalDate, formatter: DateTimeFormatter): String = date.format(formatter)

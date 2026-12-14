package app.damail.android.feature.reader.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.model.FollowUpBrief
import app.damail.android.core.model.FollowUpStatus
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.reader.FollowUpTime
import app.damail.android.feature.reader.R
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class FollowUpActions(
    val remindIn: (days: Long) -> Unit,
    val pickDate: () -> Unit,
    val stopWaiting: () -> Unit,
    val clear: () -> Unit,
)

private val REMINDER_DAYS = listOf(1L, 3L, 7L, 14L)

/** Reminder for a message the user sent: pick a delay or a date, see when it fires, stop waiting or cancel. */
@Composable
internal fun FollowUpControl(followUp: FollowUpBrief?, actions: FollowUpActions, modifier: Modifier = Modifier) {
    when (followUp?.status) {
        FollowUpStatus.Replied -> Tag(
            stringResource(R.string.reader_follow_up_replied),
            Color(0xFF52C41A),
            modifier,
            icon = DamailIcons.Check,
        )

        FollowUpStatus.Done -> Tag(
            stringResource(R.string.reader_follow_up_done),
            MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier,
            icon = DamailIcons.Check,
            onClick = actions.clear,
        )

        else -> ReminderMenu(followUp, actions, modifier)
    }
}

/** A bell: grey when there is none, tinted when one is set (with its date), red when it is due. */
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
    val pickLabel = stringResource(R.string.reader_follow_up_pick)
    val stopLabel = stringResource(R.string.reader_follow_up_no_need)
    val doneLabel = stringResource(R.string.reader_follow_up_mark_done)
    val cancelLabel = stringResource(R.string.reader_follow_up_cancel)
    val entries =
        remember(followUp, actions, labels, pickLabel) {
            val presets =
                REMINDER_DAYS.mapIndexed { i, days -> DropdownItem(text = labels[i], onClick = { actions.remindIn(days) }) } +
                    DropdownItem(text = pickLabel, onClick = actions.pickDate)
            val rest =
                buildList {
                    if (due) add(DropdownItem(text = doneLabel, onClick = actions.stopWaiting))
                    if (active) {
                        add(DropdownItem(text = cancelLabel, onClick = actions.clear))
                    } else {
                        add(DropdownItem(text = stopLabel, onClick = actions.stopWaiting))
                    }
                }
            listOf(DropdownEntry(presets), DropdownEntry(rest))
        }
    val description =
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
    val tint =
        when {
            due -> MiuixTheme.colorScheme.error
            active -> MiuixTheme.colorScheme.primary
            else -> MiuixTheme.colorScheme.onSurfaceVariantActions
        }
    OverlayIconDropdownMenu(
        entries = entries,
        modifier = modifier,
        collapseOnSelection = true,
        minWidth = ActionIconSize,
        minHeight = ActionIconSize,
        cornerRadius = 20.dp,
    ) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(DamailIcons.Notifications, contentDescription = description, tint = tint, modifier = Modifier.size(ActionGlyphSize))
            val at = followUp?.dueAt
            if (at != null && !due) {
                Text(remember(at) { Dates.short(at) }, fontSize = 12.sp, color = tint, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

/**
 * Date and time for a reminder: a day wheel (today to a year ahead), hour and minute wheels, and a check to set it.
 * miuix 0.9.4 has no date or time picker; its [NumberPicker] is the same wheel the platform pickers use. The check
 * is off while the wheels show a moment the server would refuse (already past, or less than a few minutes ahead).
 */
@Composable
internal fun FollowUpSheet(current: Instant?, now: Instant, onPick: (Instant) -> Unit, onDismiss: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val start = remember(current, now, zone) { FollowUpTime.toWheels(FollowUpTime.initial(current, now, zone), today) }
    var day by remember { mutableStateOf(start.dayOffset) }
    var hour by remember { mutableStateOf(start.hour) }
    var slot by remember { mutableStateOf(start.minuteSlot) }
    val at = FollowUpTime.toInstant(FollowUpTime.Wheels(day, hour, slot), today, zone)
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { dayFormatter(locale) }
    val wheelStyle = MiuixTheme.textStyles.body1
    OverlayBottomSheet(
        show = true,
        title = stringResource(R.string.reader_follow_up_pick_title),
        onDismissRequest = onDismiss,
        endAction = {
            ActionIcon(
                DamailIcons.Check,
                stringResource(R.string.reader_follow_up_set_action),
                onClick = { onPick(at) },
                enabled = FollowUpTime.isValid(at, now),
                tint = MiuixTheme.colorScheme.primary,
            )
        },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 16.dp),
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
    }
}

private const val DAY_WEIGHT = 2.2f
private val WheelItemHeight = 40.dp
private const val HOURS_LAST = 23

/** `Mon, Dec 15` / `12月15日周一`: the locale's own short weekday-month-day pattern. */
private fun dayFormatter(locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMEd"), locale)

private fun dayLabel(date: LocalDate, formatter: DateTimeFormatter): String = date.format(formatter)

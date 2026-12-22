package app.damail.android.feature.compose

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.AppBottomSheet
import app.damail.android.core.ui.component.GroupCard
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.theme.DamailIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import app.damail.android.core.ui.R as CoreR

/**
 * Bottom sheet for "send later": four quick choices and a date and time picker built from three
 * wheels (day, hour, minute in steps of five). Picking calls [onPick] with the chosen instant.
 */
@Composable
internal fun ScheduleSheet(show: Boolean, onDismiss: () -> Unit, onPick: (Instant) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val zone = remember { ZoneId.systemDefault() }
    // Fixed while the sheet is open so presets and the validity check agree.
    val now = remember(show) { ZonedDateTime.now(zone) }
    val start = remember(now) { SchedulePresets.defaultCustom(now) }
    var day by remember(show) { mutableIntStateOf(0) }
    var hour by remember(show) { mutableIntStateOf(start.hour) }
    var minuteStep by remember(show) { mutableIntStateOf(start.minute / MINUTE_STEP) }
    val dayOffset = (start.toLocalDate().toEpochDay() - now.toLocalDate().toEpochDay()).toInt()
    val chosen = ZonedDateTime.of(
        now.toLocalDate().plusDays((dayOffset + day).toLong()),
        LocalTime.of(hour, minuteStep * MINUTE_STEP),
        zone,
    )
    val valid = SchedulePresets.isValid(chosen, now)

    AppBottomSheet(
        show = show,
        title = stringResource(R.string.compose_schedule),
        onDismissRequest = onDismiss,
        onDismissFinished = { custom = false },
        startAction = { IconButton(onClick = onDismiss) { Icon(DamailIcons.Close, stringResource(CoreR.string.common_cancel)) } },
        endAction = if (custom) {
            {
                IconButton(onClick = {
                    onPick(chosen.toInstant())
                }, enabled = valid) {
                    Icon(DamailIcons.Check, stringResource(CoreR.string.common_confirm), tint = MiuixTheme.colorScheme.primary)
                }
            }
        } else {
            null
        },
    ) {
        if (custom) {
            CustomTime(now = now, dayOffset = dayOffset, day = day, onDay = {
                day = it
            }, hour = hour, onHour = { hour = it }, minuteStep = minuteStep, onMinute = {
                minuteStep =
                    it
            }, chosen = chosen, valid = valid)
        } else {
            Presets(now, onPick = { onPick(it.toInstant()) }, onCustom = { custom = true })
        }
    }
}

@Composable
private fun Presets(now: ZonedDateTime, onPick: (ZonedDateTime) -> Unit, onCustom: () -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val monthDay = remember(locale) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale) }
    val presets = remember(now) { SchedulePresets.presets(now) }
    GroupCard {
        presets.forEach { preset ->
            val title = when (preset.kind) {
                PresetKind.TodayEvening -> stringResource(R.string.compose_preset_evening)
                PresetKind.TomorrowMorning -> stringResource(R.string.compose_preset_tomorrow_am)
                PresetKind.TomorrowAfternoon -> stringResource(R.string.compose_preset_tomorrow_pm)
                PresetKind.NextMonday -> stringResource(R.string.compose_preset_monday, monthDay.format(preset.at))
            }
            GroupRow(title, onClick = { onPick(preset.at) })
        }
        GroupRow(stringResource(R.string.compose_pick_datetime), chevron = true, divider = false, onClick = onCustom)
    }
}

@Composable
private fun CustomTime(
    now: ZonedDateTime,
    dayOffset: Int,
    day: Int,
    onDay: (Int) -> Unit,
    hour: Int,
    onHour: (Int) -> Unit,
    minuteStep: Int,
    onMinute: (Int) -> Unit,
    chosen: ZonedDateTime,
    valid: Boolean,
) {
    val locale = LocalLocale.current.platformLocale
    val dayFormat = remember(locale) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale) }
    GroupCard {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NumberPicker(
                value = day,
                onValueChange = onDay,
                range = 0..MAX_DAYS,
                label = { dayFormat.format(now.toLocalDate().plusDays((dayOffset + it).toLong())) },
                modifier = Modifier.weight(DAY_WEIGHT),
            )
            NumberPicker(value = hour, onValueChange = onHour, range = 0..23, label = {
                it.toString().padStart(2, '0')
            }, wrapAround = true, modifier = Modifier.weight(1f))
            Text(":", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            NumberPicker(
                value = minuteStep,
                onValueChange = onMinute,
                range = 0 until (60 / MINUTE_STEP),
                label = { (it * MINUTE_STEP).toString().padStart(2, '0') },
                wrapAround = true,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            DateTimeFormatter.ofLocalizedDateTime(
                java.time.format.FormatStyle.MEDIUM,
                java.time.format.FormatStyle.SHORT,
            ).withLocale(locale).format(chosen),
            color = if (valid) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().padding(start = GroupDefaults.Inset, end = GroupDefaults.Inset, bottom = 14.dp),
            textAlign = TextAlign.Center,
        )
    }
}

private const val MINUTE_STEP = 5
private const val MAX_DAYS = 365

// Wide enough for a date with its weekday in the picker's large type.
private const val DAY_WEIGHT = 3f

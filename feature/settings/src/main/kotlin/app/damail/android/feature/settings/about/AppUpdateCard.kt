package app.damail.android.feature.settings.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.GroupSwitchRow
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowSpinner
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.update.AppUpdater
import app.damail.android.feature.settings.update.UpdateState
import app.damail.android.feature.settings.update.UpdateStep
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import kotlin.math.roundToInt

/** This app's own update (ADR 0027): one status row that is also the action, and the automatic-check switch. */
@Composable
internal fun AppUpdateCard(updater: AppUpdater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val auto by updater.autoCheck.collectAsStateWithLifecycle(initialValue = false)
    val action = MiuixTheme.colorScheme.primary
    SettingsCard {
        when (val s = state) {
            is UpdateState.Idle ->
                GroupRow(
                    title = stringResource(R.string.settings_app_check),
                    titleColor = action,
                    summary =
                    s.checkedAt?.let { at ->
                        stringResource(R.string.settings_app_up_to_date, Dates.full(Instant.ofEpochMilli(at).toString()))
                    },
                    onClick = updater::check,
                )

            UpdateState.Checking ->
                GroupRow(title = stringResource(R.string.settings_app_check), titleColor = action, trailing = { RowSpinner() })

            is UpdateState.Available ->
                GroupRow(
                    title = stringResource(R.string.settings_app_update_to, s.release.versionName),
                    titleColor = action,
                    summary = s.release.notes(LocalLocale.current.platformLocale).ifEmpty { null },
                    summaryMaxLines = Int.MAX_VALUE,
                    onClick = { updater.update() },
                )

            is UpdateState.Downloading ->
                GroupRow(
                    title = stringResource(R.string.settings_app_downloading, s.release.versionName),
                    value = "${(s.progress * 100).roundToInt()}%",
                )

            // Tapping again starts a fresh install session, for when the system's confirmation was closed some other way.
            is UpdateState.Installing ->
                GroupRow(
                    title = stringResource(R.string.settings_app_installing, s.release.versionName),
                    onClick = { updater.update() },
                    trailing = { RowSpinner() },
                )

            is UpdateState.Failed ->
                GroupRow(
                    title = stringResource(s.step.message()),
                    titleColor = MiuixTheme.colorScheme.error,
                    summary = s.release?.versionName,
                    onClick = { if (s.step == UpdateStep.Check) updater.check() else updater.update() },
                )
        }
        GroupSwitchRow(
            title = stringResource(R.string.settings_app_auto_check),
            checked = auto,
            onCheckedChange = updater::setAutoCheck,
            divider = false,
        )
    }
}

private fun UpdateStep.message(): Int = when (this) {
    UpdateStep.Check -> R.string.settings_app_check_failed
    UpdateStep.Download -> R.string.settings_app_download_failed
    UpdateStep.Verify -> R.string.settings_app_verify_failed
    UpdateStep.Install -> R.string.settings_app_install_failed
}

package app.damail.android.feature.settings.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.update.AppUpdater
import app.damail.android.feature.settings.update.UpdateState
import app.damail.android.feature.settings.update.UpdateStep
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import kotlin.math.roundToInt

/** This app's own update (ADR 0027): one status row that is also the action, and the automatic-check switch. */
@Composable
internal fun AppUpdateCard(updater: AppUpdater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val auto by updater.autoCheck.collectAsStateWithLifecycle(initialValue = false)
    SettingsCard {
        when (val s = state) {
            is UpdateState.Idle ->
                BasicComponent(
                    title = stringResource(R.string.settings_app_check),
                    summary =
                    s.checkedAt?.let { at ->
                        stringResource(R.string.settings_app_up_to_date, Dates.full(Instant.ofEpochMilli(at).toString()))
                    },
                    onClick = updater::check,
                )

            UpdateState.Checking ->
                BasicComponent(
                    title = stringResource(R.string.settings_app_check),
                    endActions = { Spinner() },
                )

            is UpdateState.Available ->
                BasicComponent(
                    title = stringResource(R.string.settings_app_update_to, s.release.versionName),
                    titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.primary),
                    summary = s.release.notes(LocalLocale.current.platformLocale).ifEmpty { null },
                    onClick = { updater.update() },
                )

            is UpdateState.Downloading ->
                BasicComponent(
                    title = stringResource(R.string.settings_app_downloading, s.release.versionName),
                    endActions = {
                        Text("${(s.progress * 100).roundToInt()}%", color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    },
                )

            // Tapping again starts a fresh install session, for when the system's confirmation was closed some other way.
            is UpdateState.Installing ->
                BasicComponent(
                    title = stringResource(R.string.settings_app_installing, s.release.versionName),
                    endActions = { Spinner() },
                    onClick = { updater.update() },
                )

            is UpdateState.Failed ->
                BasicComponent(
                    title = stringResource(s.step.message()),
                    titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
                    summary = s.release?.versionName,
                    onClick = { if (s.step == UpdateStep.Check) updater.check() else updater.update() },
                )
        }
        SwitchPreference(
            title = stringResource(R.string.settings_app_auto_check),
            checked = auto,
            onCheckedChange = updater::setAutoCheck,
        )
    }
}

@Composable
private fun Spinner() {
    InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary, size = 20.dp)
}

private fun UpdateStep.message(): Int = when (this) {
    UpdateStep.Check -> R.string.settings_app_check_failed
    UpdateStep.Download -> R.string.settings_app_download_failed
    UpdateStep.Verify -> R.string.settings_app_verify_failed
    UpdateStep.Install -> R.string.settings_app_install_failed
}

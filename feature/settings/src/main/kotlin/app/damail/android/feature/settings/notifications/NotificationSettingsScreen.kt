package app.damail.android.feature.settings.notifications

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import java.time.Instant

/** The new-mail switch (ADR 0007), its permission flow, and a shortcut to the system settings. */
@Composable
fun NotificationSettingsScreen() {
    val vm = graphViewModel { NotificationSettingsViewModel(it.settingsStore, it.newMailStates()) }
    val state by vm.state.collectAsStateWithLifecycle()
    val access = rememberNotificationAccess()
    val context = LocalContext.current

    PageScaffold(title = stringResource(R.string.settings_notifications), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "switch", contentType = "card") {
                SettingsCard {
                    SwitchPreference(
                        title = stringResource(R.string.settings_new_mail_notifications),
                        summary = if (state.enabled && !access.allowed) stringResource(R.string.settings_blocked_in_system) else null,
                        checked = state.enabled && access.allowed,
                        onCheckedChange = { on -> if (on) access.request { vm.setEnabled(true) } else vm.setEnabled(false) },
                        startAction = { RowIcon(DamailIcons.Notifications) },
                    )
                    state.lastCheckedAt?.let { millis ->
                        BasicComponent(
                            title = stringResource(R.string.settings_last_checked, Dates.short(Instant.ofEpochMilli(millis).toString())),
                        )
                    }
                }
            }
            item(key = "system", contentType = "card") {
                SettingsCard {
                    ArrowPreference(
                        title = stringResource(R.string.settings_system_notification_settings),
                        onClick = { openAppNotificationSettings(context) },
                    )
                }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

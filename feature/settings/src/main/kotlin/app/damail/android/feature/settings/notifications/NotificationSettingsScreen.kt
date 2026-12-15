package app.damail.android.feature.settings.notifications

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.RowIcon
import app.damail.android.feature.settings.SettingsCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import java.time.Instant

/**
 * The new-mail switch (ADR 0007), its permission flow, the push distributor row (ADR 0026, only when the server can
 * do Web Push), and a shortcut to the system settings.
 */
@Composable
fun NotificationSettingsScreen() {
    val vm = graphViewModel { NotificationSettingsViewModel(it.settingsStore, it.newMailStates(), it.pushControl()) }
    val state by vm.state.collectAsStateWithLifecycle()
    val access = rememberNotificationAccess()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A distributor may have been installed or chosen while the page was away.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshPush() }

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
            if (state.push.supported) {
                item(key = "push", contentType = "card") {
                    SettingsCard {
                        ArrowPreference(
                            title = stringResource(R.string.settings_unifiedpush),
                            summary = state.push.distributor?.let { remember(it) { appLabel(context, it) } }
                                ?: stringResource(R.string.settings_push_off),
                            onClick = {
                                when (val tap = pushTap(PushDistributors.installed(context))) {
                                    PushTap.GetDistributor -> PushDistributors.openInstallPage(context)

                                    is PushTap.Use ->
                                        scope.launch(Dispatchers.IO) {
                                            PushDistributors.use(context, tap.packageName)
                                            vm.refreshPush()
                                        }

                                    PushTap.Pick -> context.findActivity()?.let { activity ->
                                        PushDistributors.pick(activity) { picked -> if (picked) vm.refreshPush() }
                                    }
                                }
                            },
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

/** The distributor's name as the user knows it; the package name when the app cannot be read. */
private fun appLabel(context: Context, packageName: String): String = runCatching {
    val pm = context.packageManager
    val info =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
    pm.getApplicationLabel(info).toString()
}.getOrDefault(packageName)

package app.damail.android.feature.settings.notifications

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.component.ActionMenu
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.GroupSwitchRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.util.Dates
import app.damail.android.feature.settings.FirstCardGap
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import app.damail.android.feature.settings.endSpace
import top.yukonga.miuix.kmp.basic.DropdownItem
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
    // A distributor may have been installed or chosen while the page was away.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshPush() }

    PageScaffold(title = stringResource(R.string.settings_notifications), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "switch", contentType = "card") {
                SettingsCard(top = FirstCardGap) {
                    GroupSwitchRow(
                        title = stringResource(R.string.settings_new_mail_notifications),
                        summary = if (state.enabled && !access.allowed) stringResource(R.string.settings_blocked_in_system) else null,
                        checked = state.enabled && access.allowed,
                        onCheckedChange = { on -> if (on) access.request { vm.setEnabled(true) } else vm.setEnabled(false) },
                        divider = state.lastCheckedAt != null,
                    )
                    state.lastCheckedAt?.let { millis ->
                        GroupRow(
                            title = stringResource(R.string.settings_last_checked),
                            value = Dates.short(Instant.ofEpochMilli(millis).toString()),
                            divider = false,
                        )
                    }
                }
            }
            if (state.push.supported) {
                item(key = "push", contentType = "card") {
                    SettingsCard {
                        PushRow(state.push.distributor, onChosen = vm::useDistributor)
                    }
                }
            }
            item(key = "system", contentType = "card") {
                SettingsCard {
                    GroupRow(
                        title = stringResource(R.string.settings_system_notification_settings),
                        chevron = true,
                        divider = false,
                        onClick = { openAppNotificationSettings(context) },
                    )
                }
            }
            endSpace()
        }
    }
}

/** Who delivers the pushes. A button only when there is something to choose or to install. */
@Composable
private fun PushRow(distributor: String?, onChosen: (String) -> Unit) {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf<String?>(null) }
    // Apps come and go while the page is away.
    var choices by remember { mutableStateOf(PushDistributors.choices(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { choices = PushDistributors.choices(context) }

    val linked =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            linking?.takeIf { result.resultCode == Activity.RESULT_OK }?.let(onChosen)
            linking = null
        }

    fun choose(chosen: String) {
        if (chosen == context.packageName) return onChosen(chosen)
        linking = chosen
        try {
            linked.launch(PushDistributors.linkIntent(chosen))
        } catch (_: ActivityNotFoundException) {
            // An old distributor without a link activity.
            linking = null
            onChosen(chosen)
        }
    }

    val tap = pushTap(choices, context.packageName)
    Box {
        GroupRow(
            title = stringResource(R.string.settings_unifiedpush),
            value = distributor?.let { distributorLabel(it) } ?: stringResource(R.string.settings_push_off),
            chevron = tap != PushTap.None,
            divider = false,
            onClick =
            when (tap) {
                PushTap.None -> null
                PushTap.GetDistributor -> ({ PushDistributors.openInstallPage(context) })
                is PushTap.Link -> ({ choose(tap.distributor) })
                is PushTap.Choose -> ({ choosing = true })
            },
        )
        if (tap is PushTap.Choose) {
            ActionMenu(
                show = choosing,
                items =
                tap.distributors.map { choice ->
                    DropdownItem(distributorLabel(choice), selected = choice == distributor, onClick = { choose(choice) })
                },
                onDismiss = { choosing = false },
            )
        }
    }
}

@Composable
private fun distributorLabel(packageName: String): String {
    val context = LocalContext.current
    return if (packageName == context.packageName) {
        stringResource(R.string.settings_push_play_services)
    } else {
        remember(packageName) { appLabel(context, packageName) }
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

package app.damail.android.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.settings.language.AppLanguage
import app.damail.android.feature.settings.language.PlatformAppLanguageController
import app.damail.android.feature.settings.notifications.pushControl
import app.damail.android.feature.settings.notifications.rememberNotificationAccess
import app.damail.android.feature.settings.notifications.signOutAfterCleanup
import app.damail.android.feature.settings.update.appUpdater
import app.damail.android.feature.settings.update.release
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

/** Settings tab root: account, preferences, web-only pages, about, sign out. */
@Composable
fun SettingsTab(bottomInset: Dp) {
    val vm =
        graphViewModel { graph ->
            SettingsViewModel(
                sessions = graph.session.state,
                settings = graph.settingsStore.settings,
                language = PlatformAppLanguageController(graph.context),
                serverLocale = graph.settingsRepository(),
                signOutAction = { graph.pushControl().signOutAfterCleanup { graph.session.signOut() } },
                appScope = graph.appScope,
            )
        }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    // On means switched on here and allowed by the system (permission, app and channel settings).
    val notificationsOn = state.notifications && rememberNotificationAccess().allowed
    // This app's own update, once a check has found one (ADR 0027).
    val graph = LocalAppGraph.current
    val updater = remember(graph) { graph.appUpdater() }
    val newVersion = updater.state.collectAsStateWithLifecycle().value.release?.versionName

    ToastEffect(if (state.localeSaveFailed) stringResource(R.string.settings_locale_save_failed) else null, vm::consumeLocaleSaveFailed)

    val listState = rememberLazyListState()
    ScrollToTopOnTabReselect(listState)
    PageScaffold(title = stringResource(R.string.settings_title), onBack = null, bottomInset = bottomInset) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            state.account?.let { account ->
                item(key = "account", contentType = "card") {
                    SettingsCard {
                        BasicComponent(
                            title = account.username,
                            summary = account.host,
                            startAction = { Avatar(account.username) },
                        )
                    }
                }
            }
            item(key = "mailboxes", contentType = "card") {
                SettingsCard {
                    ArrowPreference(
                        title = stringResource(R.string.settings_mailboxes),
                        startAction = { RowIcon(DamailIcons.Mail) },
                        onClick = { navigator.push(Route.Mailboxes) },
                    )
                }
            }
            item(key = "preferences", contentType = "card") {
                SettingsCard {
                    ArrowPreference(
                        title = stringResource(R.string.settings_appearance),
                        summary = themeLabel(state.themeMode),
                        startAction = { RowIcon(DamailIcons.Palette) },
                        onClick = { navigator.push(Route.Appearance) },
                    )
                    LanguagePreference(
                        selected = state.language,
                        perApp = state.perAppLanguage,
                        onSelect = vm::setLanguage,
                        onOpenSystemSettings = { context.startActivity(Intent(Settings.ACTION_LOCALE_SETTINGS)) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.settings_notifications),
                        summary = stringResource(if (notificationsOn) R.string.settings_on else R.string.settings_off),
                        startAction = { RowIcon(DamailIcons.Notifications) },
                        onClick = { navigator.push(Route.NotificationSettings) },
                    )
                }
            }
            item(key = "web", contentType = "card") {
                SettingsCard {
                    ArrowPreference(
                        title = stringResource(CoreR.string.common_open_web),
                        startAction = { RowIcon(DamailIcons.OpenInNew) },
                        onClick = { navigator.push(Route.WebPages) },
                    )
                }
            }
            item(key = "about", contentType = "card") {
                SettingsCard {
                    ArrowPreference(
                        title = stringResource(R.string.settings_about),
                        summary = newVersion?.let { stringResource(R.string.settings_app_new_version, it) },
                        startAction = { RowIcon(DamailIcons.Info) },
                        onClick = { navigator.push(Route.About) },
                    )
                }
            }
            item(key = "sign_out", contentType = "card") {
                SettingsCard {
                    BasicComponent(
                        title = stringResource(R.string.settings_sign_out),
                        titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
                        startAction = { RowIcon(DamailIcons.Logout, MiuixTheme.colorScheme.error) },
                        onClick = { confirmSignOut = true },
                    )
                }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }

    OverlayDialog(
        show = confirmSignOut,
        title = stringResource(R.string.settings_sign_out),
        summary = state.account?.let { "${it.username} · ${it.host}" },
        onDismissRequest = { confirmSignOut = false },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            TextButton(
                text = stringResource(CoreR.string.common_cancel),
                onClick = { confirmSignOut = false },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = stringResource(R.string.settings_sign_out),
                onClick = {
                    confirmSignOut = false
                    vm.signOut()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun themeLabel(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.System -> R.string.settings_follow_system
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    },
)

/**
 * Android 13+ has per-app languages, so the choice is made here. Android 12/12L has none (ADR 0002):
 * the app follows the device, and the row opens the system language settings instead.
 */
@Composable
private fun LanguagePreference(selected: AppLanguage, perApp: Boolean, onSelect: (AppLanguage) -> Unit, onOpenSystemSettings: () -> Unit) {
    val title = stringResource(R.string.settings_language)
    if (perApp) {
        val system = stringResource(R.string.settings_follow_system)
        val zh = stringResource(R.string.settings_language_zh)
        val en = stringResource(R.string.settings_language_en)
        val items = remember(system, zh, en) { listOf(system, zh, en) }
        OverlayDropdownPreference(
            title = title,
            items = items,
            selectedIndex = selected.ordinal,
            onSelectedIndexChange = { onSelect(AppLanguage.entries[it]) },
            startAction = { RowIcon(DamailIcons.Language) },
        )
    } else {
        val locale = LocalLocale.current.platformLocale
        val device = locale.getDisplayName(locale)
        ArrowPreference(title = title, summary = device, startAction = { RowIcon(DamailIcons.Language) }, onClick = onOpenSystemSettings)
    }
}

@Composable
private fun Avatar(name: String) {
    val initial = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(MiuixTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = MiuixTheme.colorScheme.onPrimary, fontWeight = FontWeight.Medium, fontSize = 17.sp)
    }
}

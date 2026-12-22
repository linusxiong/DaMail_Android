package app.damail.android.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.AppAlert
import app.damail.android.core.ui.component.GroupButtonRow
import app.damail.android.core.ui.component.GroupDefaults
import app.damail.android.core.ui.component.GroupRow
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.component.rememberLast
import app.damail.android.core.ui.graphViewModel
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.navigation.ScrollToTopOnTabReselect
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.settings.language.LanguageSaveFailure
import app.damail.android.feature.settings.language.label
import app.damail.android.feature.settings.language.languageSetting
import app.damail.android.feature.settings.notifications.pushControl
import app.damail.android.feature.settings.notifications.rememberNotificationAccess
import app.damail.android.feature.settings.notifications.signOutAfterCleanup
import app.damail.android.feature.settings.update.appUpdater
import app.damail.android.feature.settings.update.release
import top.yukonga.miuix.kmp.basic.Text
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
                language = graph.languageSetting(),
                signOutAction = { graph.pushControl().signOutAfterCleanup { graph.session.signOut() } },
                appScope = graph.appScope,
            )
        }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    // On means switched on here and allowed by the system (permission, app and channel settings).
    val notificationsOn = state.notifications && rememberNotificationAccess().allowed
    // This app's own update, once a check has found one (ADR 0027).
    val graph = LocalAppGraph.current
    val updater = remember(graph) { graph.appUpdater() }
    val newVersion = updater.state.collectAsStateWithLifecycle().value.release?.versionName

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshLanguage() }
    LanguageSaveFailure(remember(graph) { graph.languageSetting() })

    val listState = rememberLazyListState()
    ScrollToTopOnTabReselect(listState)
    PageScaffold(title = stringResource(R.string.settings_title), onBack = null, bottomInset = bottomInset) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
            state.account?.let { account ->
                item(key = "account", contentType = "account") {
                    SettingsCard(top = FirstCardGap) { AccountRow(account) }
                }
            }
            item(key = "mailboxes", contentType = "card") {
                SettingsCard {
                    GroupRow(
                        title = stringResource(R.string.settings_mailboxes),
                        icon = DamailIcons.MailFilled,
                        iconBackground = AppleColors.Blue,
                        chevron = true,
                        divider = false,
                        onClick = { navigator.push(Route.Mailboxes) },
                    )
                }
            }
            item(key = "preferences", contentType = "card") {
                SettingsCard {
                    GroupRow(
                        title = stringResource(R.string.settings_appearance),
                        icon = DamailIcons.PaletteFilled,
                        iconBackground = AppleColors.Indigo,
                        value = state.themeMode.label(),
                        chevron = true,
                        onClick = { navigator.push(Route.Appearance) },
                    )
                    GroupRow(
                        title = stringResource(R.string.settings_mail_categories),
                        icon = DamailIcons.Category,
                        iconBackground = AppleColors.Orange,
                        value = stringResource(if (state.mailCategories) R.string.settings_on else R.string.settings_off),
                        chevron = true,
                        onClick = { navigator.push(Route.InboxTabs) },
                    )
                    LanguageRow(value = if (state.perAppLanguage) state.language.label() else null)
                    GroupRow(
                        title = stringResource(R.string.settings_notifications),
                        icon = DamailIcons.NotificationsFilled,
                        iconBackground = AppleColors.Red,
                        value = stringResource(if (notificationsOn) R.string.settings_on else R.string.settings_off),
                        chevron = true,
                        divider = false,
                        onClick = { navigator.push(Route.NotificationSettings) },
                    )
                }
            }
            item(key = "more", contentType = "card") {
                SettingsCard {
                    GroupRow(
                        title = stringResource(CoreR.string.common_open_web),
                        icon = DamailIcons.OpenInNew,
                        iconBackground = AppleColors.Blue,
                        chevron = true,
                        onClick = { navigator.push(Route.WebPages) },
                    )
                    GroupRow(
                        title = stringResource(R.string.settings_about),
                        icon = DamailIcons.InfoFilled,
                        iconBackground = AppleColors.Gray,
                        value = newVersion?.let { stringResource(R.string.settings_app_new_version, it) },
                        valueColor = MiuixTheme.colorScheme.primary,
                        chevron = true,
                        divider = false,
                        onClick = { navigator.push(Route.About) },
                    )
                }
            }
            item(key = "sign_out", contentType = "card") {
                SettingsCard {
                    GroupButtonRow(
                        text = stringResource(R.string.settings_sign_out),
                        color = MiuixTheme.colorScheme.error,
                        onClick = { confirmSignOut = true },
                    )
                }
            }
            endSpace()
        }
    }

    AppAlert(
        show = confirmSignOut,
        title = stringResource(R.string.settings_sign_out_title),
        message = rememberLast(state.account)?.let { "${it.username}\n${it.host}" },
        confirmText = stringResource(R.string.settings_sign_out),
        destructive = true,
        onConfirm = {
            confirmSignOut = false
            vm.signOut()
        },
        onDismissRequest = { confirmSignOut = false },
    )
}

@Composable
internal fun ThemeMode.label(): String = stringResource(
    when (this) {
        ThemeMode.System -> R.string.settings_theme_auto
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    },
)

/**
 * Android 13+ has per-app languages, so the row opens the choice. Android 12/12L has none (ADR 0002): [value] is null,
 * the row shows the device language and opens the system language settings instead.
 */
@Composable
private fun LanguageRow(value: String?) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    GroupRow(
        title = stringResource(R.string.settings_language),
        icon = DamailIcons.Language,
        iconBackground = AppleColors.Teal,
        value = value ?: locale.getDisplayName(locale),
        chevron = true,
        onClick = {
            if (value != null) {
                navigator.push(Route.LanguageSettings)
            } else {
                context.startActivity(Intent(Settings.ACTION_LOCALE_SETTINGS))
            }
        },
    )
}

@Composable
private fun AccountRow(account: AccountInfo) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = GroupDefaults.Inset, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Avatar(account.username)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                account.username,
                fontSize = 20.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.SemiBold,
                // The user name is often a whole e-mail address.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                account.host,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Avatar(name: String) {
    val initial = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(MiuixTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = MiuixTheme.colorScheme.onPrimary, fontWeight = FontWeight.Medium, fontSize = 25.sp)
    }
}

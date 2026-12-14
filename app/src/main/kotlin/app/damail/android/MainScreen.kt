package app.damail.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MainTab
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.assistant.AssistantTab
import app.damail.android.feature.home.HomeTab
import app.damail.android.feature.mail.MailTab
import app.damail.android.feature.settings.SettingsTab
import app.damail.android.feature.settings.notifications.NotificationPermissionPrompt
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold

/** Bottom bar height the tab pages reserve below their content. */
private val BottomBarInset = 64.dp

/**
 * Tabbed home. Each tab is its own page with its own top bar; tab state survives switching via a
 * SaveableStateHolder (no pager: rows in the mail list use horizontal swipes).
 */
@Composable
fun MainScreen() {
    val navigator = LocalNavigator.current
    val holder = rememberSaveableStateHolder()
    val tabs = listOf(
        Triple(MainTab.Mail, stringResource(R.string.tab_mail), DamailIcons.Inbox),
        Triple(MainTab.Home, stringResource(R.string.tab_home), DamailIcons.Home),
        Triple(MainTab.Assistant, stringResource(R.string.tab_assistant), DamailIcons.Sparkle),
        Triple(MainTab.Settings, stringResource(R.string.tab_settings), DamailIcons.Settings),
    )
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { (tab, label, icon): Triple<MainTab, String, ImageVector> ->
                    NavigationBarItem(
                        selected = navigator.tab == tab,
                        onClick = { navigator.selectTab(tab) },
                        icon = icon,
                        label = label,
                    )
                }
            }
        },
    ) { padding ->
        // One-time notification permission request after sign-in (Android 13+).
        NotificationPermissionPrompt()
        Box(Modifier.fillMaxSize()) {
            val inset = padding.calculateBottomPadding().takeIf { it > 0.dp } ?: BottomBarInset
            holder.SaveableStateProvider(navigator.tab) {
                when (navigator.tab) {
                    MainTab.Mail -> MailTab(bottomInset = inset)
                    MainTab.Home -> HomeTab(bottomInset = inset)
                    MainTab.Assistant -> AssistantTab(bottomInset = inset)
                    MainTab.Settings -> SettingsTab(bottomInset = inset)
                }
            }
        }
    }
}

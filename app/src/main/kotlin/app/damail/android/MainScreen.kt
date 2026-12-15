package app.damail.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.glass.GlassBackdropHost
import app.damail.android.core.ui.component.glass.GlassTab
import app.damail.android.core.ui.component.glass.GlassTabBar
import app.damail.android.core.ui.component.glass.GlassTabBarDefaults
import app.damail.android.core.ui.component.glass.LocalGlassBackdropHost
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.MainTab
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.assistant.AssistantTab
import app.damail.android.feature.home.HomeTab
import app.damail.android.feature.mail.MailTab
import app.damail.android.feature.settings.SettingsTab
import app.damail.android.feature.settings.notifications.NotificationPermissionPrompt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/**
 * Tabbed home. Each tab is its own page with its own top bar; tab state survives switching via a
 * SaveableStateHolder (no pager: rows in the mail list use horizontal swipes).
 *
 * The tab bar is a floating glass capsule over the page. The page is laid out under it and receives
 * the space it occupies as `bottomInset` (bar, gap and navigation bar inset), so the last list item
 * and the mail FAB clear the bar while the rest of the content scrolls behind it. The page
 * publishes its content recording through [GlassBackdropHost] for the capsule to refract.
 */
@Composable
fun MainScreen() {
    val navigator = LocalNavigator.current
    val holder = rememberSaveableStateHolder()
    val backdropHost = remember { GlassBackdropHost() }
    val tabs = MainTab.entries
    val navigationBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val inset = GlassTabBarDefaults.occupied(navigationBarInset)
    // One-time notification permission request after sign-in (Android 13+).
    NotificationPermissionPrompt()
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalGlassBackdropHost provides backdropHost) {
            holder.SaveableStateProvider(navigator.tab) {
                when (navigator.tab) {
                    MainTab.Mail -> MailTab(bottomInset = inset)
                    MainTab.Home -> HomeTab(bottomInset = inset)
                    MainTab.Assistant -> AssistantTab(bottomInset = inset)
                    MainTab.Settings -> SettingsTab(bottomInset = inset)
                }
            }
        }
        GlassTabBar(
            selectedIndex = navigator.tab.ordinal,
            onSelect = { navigator.selectTab(tabs[it]) },
            tabsCount = tabs.size,
            backdrop = backdropHost.backdrop,
            modifier =
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navigationBarInset + GlassTabBarDefaults.BottomGap)
                .padding(horizontal = GlassTabBarDefaults.SideMargin)
                .widthIn(max = GlassTabBarDefaults.MaxWidth)
                .fillMaxWidth(),
        ) {
            tabs.forEach { tab ->
                GlassTab(selected = navigator.tab == tab, onClick = { navigator.selectTab(tab) }) {
                    val label = stringResource(tab.label())
                    Icon(tab.icon(), contentDescription = null)
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                    )
                }
            }
        }
    }
}

private fun MainTab.label(): Int = when (this) {
    MainTab.Mail -> R.string.tab_mail
    MainTab.Home -> R.string.tab_home
    MainTab.Assistant -> R.string.tab_assistant
    MainTab.Settings -> R.string.tab_settings
}

@Composable
private fun MainTab.icon() = when (this) {
    MainTab.Mail -> DamailIcons.Inbox
    MainTab.Home -> DamailIcons.Home
    MainTab.Assistant -> DamailIcons.Sparkle
    MainTab.Settings -> DamailIcons.Settings
}

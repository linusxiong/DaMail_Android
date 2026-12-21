package app.damail.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.ui.component.glass.GlassIconButton
import app.damail.android.core.ui.component.glass.GlassTab
import app.damail.android.core.ui.component.glass.GlassTabBar
import app.damail.android.core.ui.component.glass.GlassTabBarDefaults
import app.damail.android.core.ui.component.glass.LocalPageBackdrop
import app.damail.android.core.ui.component.glass.rememberGlassBackdrop
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.LocalTabReselect
import app.damail.android.core.ui.navigation.MainTab
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.feature.assistant.AssistantTab
import app.damail.android.feature.home.HomeTab
import app.damail.android.feature.mail.MailTab
import app.damail.android.feature.settings.SettingsTab
import app.damail.android.feature.settings.diagnostics.CrashReportPrompt
import app.damail.android.feature.settings.notifications.NotificationPermissionPrompt
import app.damail.android.feature.settings.update.UpdatePrompt
import com.kyant.backdrop.backdrops.layerBackdrop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/**
 * Tabbed home: a [HorizontalPager] with one page per tab, switched only by the tab bar (no swiping:
 * rows in the mail list use horizontal swipes) with a spring slide, like KernelSU. Every tab stays
 * composed, so its state and scroll position survive a switch. `Navigator.tab` is the source of
 * truth; the pager follows it ([FollowSelectedTab]) and the bar reads it directly, so the selected
 * tab changes the moment the bar is tapped, not when the slide settles.
 *
 * The tab bar is a floating glass capsule over the pager, with a round compose button detached beside it. The pages are laid out under it and receive
 * the space it occupies as `bottomInset` (bar, gap and navigation bar inset), so the last list item
 * and the mail FAB clear the bar while the rest of the content scrolls behind it. The whole pager is
 * recorded once for the capsule to refract (also while two pages are sliding past each other); each
 * page records its own content separately for its top bar.
 */
@Composable
fun MainScreen() {
    val navigator = LocalNavigator.current
    val tabs = MainTab.entries
    val pagerState = rememberPagerState(initialPage = navigator.tab.ordinal) { tabs.size }
    FollowSelectedTab(pagerState, navigator.tab)
    val preloaded = rememberPreloadedPages(tabs.size - 1)
    val backdrop = rememberGlassBackdrop()
    val navigationBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val inset = GlassTabBarDefaults.occupied(navigationBarInset)
    // One-time notification permission request after sign-in (Android 13+).
    NotificationPermissionPrompt()
    // After a crash: asks once whether to send the report (here, so never during the setup wizard).
    CrashReportPrompt()
    // Daily check for a new app version while in front, and the one-time "new version" dialog (ADR 0027).
    UpdatePrompt()
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier =
            Modifier
                .fillMaxSize()
                // The empty graphicsLayer gives the pages one render node that the recording references
                // instead of drawing them a second time.
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop).graphicsLayer { } else Modifier),
            beyondViewportPageCount = preloaded,
            userScrollEnabled = false,
            overscrollEffect = null,
        ) { page ->
            val tab = tabs[page]
            // Re-taps on this page's own tab: its list scrolls to the top and its title expands again.
            val reselect = remember(navigator, tab) { navigator.reselections.filter { it == tab }.map { } }
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                when (tab) {
                    MainTab.Mail -> MailTab(bottomInset = inset)
                    MainTab.Home -> HomeTab(bottomInset = inset)
                    MainTab.Assistant -> AssistantTab(bottomInset = inset)
                    MainTab.Settings -> SettingsTab(bottomInset = inset)
                }
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navigationBarInset + GlassTabBarDefaults.BottomGap)
                .padding(horizontal = GlassTabBarDefaults.SideMargin)
                .widthIn(max = GlassTabBarDefaults.MaxWidth)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassTabBar(
                selectedIndex = navigator.tab.ordinal,
                onSelect = { navigator.tapTab(tabs[it]) },
                onReselect = { navigator.tapTab(tabs[it]) },
                tabsCount = tabs.size,
                backdrop = backdrop,
                modifier = Modifier.weight(1f),
            ) {
                tabs.forEach { tab ->
                    GlassTab(selected = navigator.tab == tab, onClick = { navigator.tapTab(tab) }) {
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
            // iOS 26 detaches the one action that matters everywhere from the tabs; in a mail app that is writing.
            CompositionLocalProvider(LocalPageBackdrop provides backdrop) {
                GlassIconButton(
                    icon = DamailIcons.Edit,
                    contentDescription = stringResource(R.string.compose),
                    onClick = { navigator.push(Route.Compose()) },
                    size = GlassTabBarDefaults.Height,
                )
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

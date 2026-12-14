package app.damail.android.feature.settings.web

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.damail.android.core.network.ServerUrls
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.component.PageScaffold
import app.damail.android.core.ui.navigation.rememberPop
import app.damail.android.core.ui.theme.DamailIcons
import app.damail.android.core.ui.util.openUrl
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.SettingsCard
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.damail.android.core.ui.R as CoreR

internal class WebPage(val path: String, @StringRes val title: Int)

internal class WebGroup(val id: String, @StringRes val title: Int, val pages: List<WebPage>)

/**
 * The configuration pages that stay on the web (ADR 0006), with the web app's routes and names
 * (web/src/App.tsx, i18n layout.settings). Changing a route here means checking the web app first.
 */
internal val WebGroups =
    listOf(
        WebGroup(
            "accounts",
            R.string.settings_web_group_accounts,
            listOf(
                WebPage("/settings/accounts", R.string.settings_web_accounts),
                WebPage("/settings/oauth", R.string.settings_web_oauth_apps),
                WebPage("/settings/proxies", R.string.settings_web_proxies),
            ),
        ),
        WebGroup(
            "api",
            R.string.settings_web_group_api,
            listOf(
                WebPage("/settings/mcp", R.string.settings_web_mcp),
                WebPage("/settings/api", R.string.settings_web_api_keys),
                WebPage("/settings/mcp-oauth", R.string.settings_web_oauth_settings),
                WebPage("/settings/mcp-authorizations", R.string.settings_web_oauth_grants),
            ),
        ),
        WebGroup(
            "ai",
            R.string.settings_web_group_ai,
            listOf(
                WebPage("/ai/models", R.string.settings_web_ai_models),
                WebPage("/ai/analysis", R.string.settings_web_ai_analysis),
                WebPage("/ai/labels", R.string.settings_web_ai_labels),
                WebPage("/ai/prompts", R.string.settings_web_ai_prompts),
                WebPage("/ai/rules", R.string.settings_web_ai_rules),
                WebPage("/ai/requests", R.string.settings_web_ai_requests),
                WebPage("/ai/stats", R.string.settings_web_ai_stats),
            ),
        ),
        WebGroup(
            "security",
            R.string.settings_web_group_security,
            listOf(
                WebPage("/security", R.string.settings_web_security_mode),
                WebPage("/security/rules", R.string.settings_web_security_rules),
                WebPage("/security/brands", R.string.settings_web_security_brands),
                WebPage("/security/trusted", R.string.settings_web_security_trusted),
            ),
        ),
        WebGroup(
            "notify",
            R.string.settings_web_group_notify,
            listOf(
                WebPage("/notify/channels", R.string.settings_web_notify_channels),
                WebPage("/notify/deliveries", R.string.settings_web_notify_deliveries),
            ),
        ),
        WebGroup(
            "other",
            R.string.settings_web_group_other,
            listOf(
                WebPage("/reports", R.string.settings_web_reports),
                WebPage("/audit", R.string.settings_web_audit),
            ),
        ),
    )

/** "Open on web": every page opens the signed-in instance in a Custom Tab. */
@Composable
fun WebPagesScreen() {
    val context = LocalContext.current
    // Resolved once here instead of per row (CompositionLocal reads stay out of lazy items).
    val base = LocalAppGraph.current.session.current()
    PageScaffold(title = stringResource(CoreR.string.common_open_web), onBack = rememberPop()) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            items(WebGroups, key = { it.id }, contentType = { "group" }) { group ->
                SmallTitle(stringResource(group.title))
                SettingsCard {
                    group.pages.forEach { page ->
                        BasicComponent(
                            title = stringResource(page.title),
                            endActions = {
                                Icon(
                                    DamailIcons.OpenInNew,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                            enabled = base != null,
                            onClick = { base?.let { context.openUrl(ServerUrls.resolve(it, page.path).toString()) } },
                        )
                    }
                }
            }
            item(key = "end", contentType = "spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

package app.damail.android.feature.settings.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.LocalNavigator
import app.damail.android.core.ui.navigation.Route
import app.damail.android.feature.settings.R
import app.damail.android.feature.settings.diagnostics.crashReporter
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val NOTES_MAX_HEIGHT_DP = 240

/**
 * Sits in `MainScreen` (never during the setup wizard): runs the daily automatic check whenever the app comes to the
 * front, and when that check finds a new version, asks once whether to update. Waits while a crash report prompt is up.
 */
@Composable
fun UpdatePrompt() {
    val graph = LocalAppGraph.current
    val updater = remember(graph) { graph.appUpdater() }
    if (!updater.enabled) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(updater, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { updater.checkIfDue() }
    }
    val release by updater.prompt.collectAsStateWithLifecycle()
    val crash by remember(graph) { graph.crashReporter().prompt }.collectAsStateWithLifecycle(null)
    val navigator = LocalNavigator.current
    val shown = release?.takeIf { crash == null } ?: return
    UpdateDialog(
        release = shown,
        onLater = updater::dismissPrompt,
        onUpdate = {
            updater.update(shown)
            navigator.push(Route.About)
        },
    )
}

@Composable
private fun UpdateDialog(release: AppRelease, onLater: () -> Unit, onUpdate: () -> Unit) {
    val notes = release.notes(LocalLocale.current.platformLocale)
    OverlayDialog(
        show = true,
        title = stringResource(R.string.settings_app_new_version, release.versionName),
        onDismissRequest = onLater,
    ) {
        Column {
            if (notes.isNotEmpty()) {
                Text(
                    text = notes,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = NOTES_MAX_HEIGHT_DP.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 12.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                TextButton(text = stringResource(R.string.settings_app_later), onClick = onLater, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(R.string.settings_app_update),
                    onClick = onUpdate,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

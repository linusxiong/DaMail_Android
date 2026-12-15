package app.damail.android.feature.settings.notifications

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.damail.android.core.ui.LocalAppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Whether the system lets the app post notifications, and the flow to get there (POST_NOTIFICATIONS
 * on Android 13+, then the app's notification settings when the user denied for good).
 */
@Stable
class NotificationAccess internal constructor(private val context: Context) {
    var allowed by mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
        private set

    internal var launcher: ((String) -> Unit)? = null
    private var onGranted: (() -> Unit)? = null

    internal fun refresh() {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Runs [granted] right away when allowed; otherwise asks, or sends the user to settings when asking is pointless. */
    fun request(granted: () -> Unit) {
        refresh()
        if (allowed) return granted()
        val canAsk =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (canAsk && launcher != null) {
            onGranted = granted
            launcher?.invoke(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openAppNotificationSettings(context)
        }
    }

    internal fun onPermissionResult(isGranted: Boolean) {
        refresh()
        val callback = onGranted
        onGranted = null
        when {
            isGranted && allowed -> callback?.invoke()

            // Granted but still blocked (app or channel switched off), or denied for good (the system will not
            // show the dialog again): the settings page is the only way left.
            isGranted || !shouldShowRationale() -> openAppNotificationSettings(context)
        }
    }

    private fun shouldShowRationale(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val activity = context.findActivity() ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
fun rememberNotificationAccess(): NotificationAccess {
    val context = LocalContext.current
    val access = remember(context) { NotificationAccess(context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), access::onPermissionResult)
    SideEffect { access.launcher = { launcher.launch(it) } }
    // The user may change it in system settings and come back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access.refresh() }
    return access
}

fun openAppNotificationSettings(context: Context) {
    val intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No settings app to show it; nothing else to try.
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val PROMPT_DELAY_MILLIS = 2_000L

/**
 * Asks for POST_NOTIFICATIONS once after sign-in (Android 13+): shortly after the main screen is
 * up and the app is resumed, never again after that, and only while notifications are switched on.
 */
@Composable
fun NotificationPermissionPrompt() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val graph = LocalAppGraph.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        delay(PROMPT_DELAY_MILLIS)
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        val store = graph.settingsStore
        if (store.notificationPromptShown() || !store.settings.first().notifications) return@LaunchedEffect
        store.markNotificationPromptShown()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

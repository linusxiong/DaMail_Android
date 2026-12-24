package app.damail.android

import android.content.Intent
import android.os.Bundle
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.damail.android.core.ui.LocalAppGraph
import app.damail.android.core.ui.navigation.MailtoLink
import app.damail.android.core.ui.navigation.Route
import app.damail.android.core.ui.theme.DamailTheme
import app.damail.android.crash.debugCrashTools
import app.damail.android.feature.settings.diagnostics.LocalDiagnosticsDebugTools
import app.damail.android.feature.settings.notifications.NotificationIntents
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** Route requested from outside (mailto:, notification tap); consumed by the nav host. */
    private val pendingRoute = MutableStateFlow<Route?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as DamailApplication
        val graph = app.graph
        // Only the launch intent: a recreated activity (rotation, language change) must not replay it.
        if (savedInstanceState == null) handleIntent(intent)

        // Keep the system splash until the stored session and settings are known and the first screen is composed with them: no
        // flash of the sign-in screen, of the default theme, or of an empty window.
        var composed = false
        val content = findViewById<android.view.View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!composed) return false
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
            },
        )

        setContent {
            val settings by app.settings.collectAsStateWithLifecycle()
            settings?.let {
                CompositionLocalProvider(LocalAppGraph provides graph, LocalDiagnosticsDebugTools provides debugCrashTools) {
                    DamailTheme(it) {
                        AppRoot(pendingRoute)
                    }
                }
                SideEffect { composed = true }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as DamailApplication).newMail.onResumed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * The activity is exported (launcher, mailto:), so every intent is untrusted input
     * (docs/spec/security.md): only known shapes are accepted, values are length-checked.
     * Known shapes: `mailto:` (compose, RFC 6068 fields; see [MailtoLink]) and the notification tap (open a thread).
     */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        NotificationIntents.threadIdOf(intent)?.let {
            pendingRoute.value = Route.Thread(it)
            return
        }
        val data = intent.data ?: return
        val action = intent.action
        if ((action == Intent.ACTION_SENDTO || action == Intent.ACTION_VIEW) && data.scheme.equals("mailto", ignoreCase = true)) {
            // The encoded form: MailtoLink decodes each field itself, so `%2C` and `%26` keep their meaning.
            pendingRoute.value = MailtoLink.parse(data.toString(), mailtoExtras(intent))
        }
    }

    /** Senders may also pass the fields as extras; a malformed extras bundle must never crash the launch. */
    private fun mailtoExtras(intent: Intent): MailtoLink.Extras = try {
        fun list(key: String) = intent.getStringArrayExtra(key)?.filterNotNull()?.take(MAX_EXTRA_ITEMS).orEmpty()
        MailtoLink.Extras(
            to = list(Intent.EXTRA_EMAIL),
            cc = list(Intent.EXTRA_CC),
            bcc = list(Intent.EXTRA_BCC),
            subject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
        )
    } catch (_: RuntimeException) {
        MailtoLink.Extras()
    }

    private companion object {
        const val MAX_EXTRA_ITEMS = 20
    }
}

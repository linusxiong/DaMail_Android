package app.damail.android

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.StrictMode
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import app.damail.android.core.crash.CrashHandler
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.data.settings.AppSettings
import app.damail.android.crash.crashConfig
import app.damail.android.crash.startCrashReporting
import app.damail.android.feature.settings.notifications.NewMailBackground
import app.damail.android.feature.settings.update.UpdateConfig
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class DamailApplication :
    Application(),
    SingletonImageLoader.Factory,
    Configuration.Provider {
    lateinit var graph: AppGraph
        private set

    /** The stored settings, null until they and the session are known: what the first frame needs. */
    lateinit var settings: StateFlow<AppSettings?>
        private set

    /** Background new-mail check (ADR 0007): scheduling follows the session and the notification switch. */
    internal val newMail by lazy {
        NewMailBackground(
            graph = graph,
            activity = ComponentName(this, MainActivity::class.java),
            isForeground = { ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) },
        )
    }

    /** On-demand WorkManager setup (the default initializer is removed in the manifest) so workers can reach the graph. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(newMail.workerFactory).build()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // First thing: before the graph, WorkManager or any screen exists. Needs no DI and no coroutines;
        // it writes the report to private storage and hands the crash on (ADR crash reporting).
        CrashHandler.install(base, crashConfig())
    }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
        }
        graph = AppGraph(this, isDebug = BuildConfig.DEBUG, versionName = BuildConfig.VERSION_NAME)
        // Before anything asks for the updater (ADR 0027).
        graph.singleton(UpdateConfig::class) { UpdateConfig(BuildConfig.UPDATE_INDEX, BuildConfig.UPDATE_SIGNER) }

        val sessionKnown = graph.session.state.map { it !is SessionState.Loading }.distinctUntilChanged()
        settings =
            combine(graph.settingsStore.settings, sessionKnown) { settings, known -> settings.takeIf { known } }
                .stateIn(graph.appScope, SharingStarted.Eagerly, null)

        // SSE only while visible (ADR 0007). Passed on off the main thread: the first use builds the HTTP client, and the app
        // comes to the front before its first frame.
        val visible = MutableStateFlow(false)
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    visible.value = true
                }

                override fun onStop(owner: LifecycleOwner) {
                    visible.value = false
                }
            },
        )
        graph.appScope.launch { visible.dropWhile { !it }.collect { graph.liveEvents.setForeground(it) } }
        graph.appScope.launch { graph.cache.trim(TimeUnit.DAYS.toMillis(30)) }
        startCrashReporting(graph)
        newMail.start()
    }

    /** Images (sender icons, inline attachments) go through the authenticated client. */
    override fun newImageLoader(context: android.content.Context): ImageLoader = ImageLoader
        .Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { graph.network.client })) }
        .build()
}

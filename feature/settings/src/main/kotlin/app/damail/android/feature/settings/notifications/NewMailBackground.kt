package app.damail.android.feature.settings.notifications

import android.content.ComponentName
import android.os.Build
import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.work.WorkerFactory
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.SessionState
import app.damail.android.core.network.api.ChannelsApi
import app.damail.android.feature.settings.settingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The single per-user baseline store (one DataStore file must have exactly one instance). */
fun AppGraph.newMailStates(): NewMailStates = singleton(NewMailStateStore::class) {
    NewMailStateStore(
        PreferenceDataStoreFactory.create(corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }) {
            it.context.preferencesDataStoreFile("new_mail")
        },
    )
}

/** The single store of the push registration (one DataStore file must have exactly one instance). */
fun AppGraph.pushRegistrations(): PushRegistrations = singleton(PushRegistrationStore::class) {
    PushRegistrationStore(
        PreferenceDataStoreFactory.create(corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }) {
            it.context.preferencesDataStoreFile("push")
        },
    )
}

/** The push registration once the app has started it; a do-nothing stand-in before that (screens in tests). */
fun AppGraph.pushControl(): PushControl = PushRuntime.control ?: NoPushControl

/** Name of the server channel this install creates; the device model tells several phones apart in the web UI. */
internal fun channelName(model: String): String = "DaMail Android · ${model.trim().take(MAX_MODEL_LENGTH)}".trimEnd(' ', '·')

private const val MAX_MODEL_LENGTH = 40

/**
 * Applies [backgroundPlan] whenever the session or the switch changes. Separate from Android so the
 * scheduling decisions are tested with fakes.
 */
class BackgroundController(
    private val session: Flow<SessionState>,
    private val enabled: Flow<Boolean>,
    private val scheduler: WorkScheduler,
    /** Clears posted notifications and the stored baseline. */
    private val forget: suspend () -> Unit,
) {
    suspend fun run() {
        combine(session, enabled, ::backgroundPlan).distinctUntilChanged().collect { plan ->
            when (plan) {
                BackgroundPlan.Schedule -> scheduler.schedule()

                BackgroundPlan.Cancel -> {
                    scheduler.cancel()
                    forget()
                }

                BackgroundPlan.None -> Unit
            }
        }
    }
}

/**
 * Wires background new-mail notifications into the app (ADR 0007). The Application creates one,
 * calls [start] and hands [workerFactory] to WorkManager.
 *
 * @param activity the launcher activity notifications open
 * @param isForeground whether the app is visible; nothing is posted then, live events cover it
 */
class NewMailBackground(private val graph: AppGraph, private val activity: ComponentName, private val isForeground: () -> Boolean) {
    private val notifier by lazy { AndroidNewMailNotifier(graph.context, activity) }

    private val serverEvents by lazy { AndroidServerEventNotifier(graph.context, activity) }

    val workerFactory: WorkerFactory = NewMailWorkerFactory(::checker) { PushRuntime.control?.refresh() }

    private fun checker() = NewMailChecker(
        inbox = { graph.settingsRepository().inbox() },
        states = graph.newMailStates(),
        notifier = notifier,
        user = { graph.sessionStore.current()?.userKey() },
        enabled = { graph.settingsStore.settings.first().notifications },
        isForeground = isForeground,
    )

    fun start() {
        startPush()
        graph.appScope.launch {
            withContext(Dispatchers.IO) {
                notifier.ensureChannel()
                serverEvents.ensureChannel()
            }
            val controller =
                BackgroundController(
                    session = graph.session.state,
                    enabled = graph.settingsStore.settings.map { it.notifications },
                    scheduler = WorkManagerScheduler(graph.context),
                    forget = {
                        notifier.clearAll()
                        graph.newMailStates().clear()
                    },
                )
            controller.run()
        }
    }

    /**
     * The app is in front (again): the user may just have allowed notifications, in the dialog or in the system settings.
     * Records what is in the inbox now, so that the next mail counts as new (see [NewMailChecker.needsBaseline]).
     */
    fun onResumed() {
        graph.appScope.launch { if (checker().needsBaseline()) WorkManagerMailCheck(graph.context).checkNow() }
    }

    /** Built on first use, off the main thread (it reaches into the network stack). */
    private val registrar: PushRegistrar by lazy {
        PushRegistrar(
            session = graph.session.state,
            enabled = graph.settingsStore.settings.map { it.notifications },
            connector = AndroidPushConnector(graph.context),
            channels = ApiChannelGateway(graph.network.service<ChannelsApi>()),
            registrations = graph.pushRegistrations(),
            deviceName = channelName(Build.MODEL),
            scope = graph.appScope,
            onError = { Log.w(PUSH_TAG, "push registration step failed", it) },
        )
    }

    /**
     * UnifiedPush (ADR 0026): registers with a distributor and the server while signed in with notifications on.
     * The events are set before anything can arrive: this runs in `Application.onCreate`, ahead of the connector's
     * receiver and of the service it binds to.
     */
    private fun startPush() {
        PushRuntime.control =
            object : PushControl {
                override val state get() = registrar.state

                override fun refresh() = registrar.refresh()

                override fun use(distributor: String) = registrar.use(distributor)

                override suspend fun beforeSignOut() = registrar.beforeSignOut()
            }
        PushRuntime.events =
            PushEventHandler(
                endpoints = { registrar },
                trigger = WorkManagerMailCheck(graph.context),
                notifier = serverEvents,
                active = {
                    graph.session.state.value is SessionState.SignedIn &&
                        graph.settingsStore.settings
                            .first()
                            .notifications
                },
                scope = graph.appScope,
            )
        graph.appScope.launch { registrar.run() }
    }

    private companion object {
        const val PUSH_TAG = "DamailPush"
    }
}

package app.damail.android.feature.settings.notifications

import android.content.ComponentName
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.work.WorkerFactory
import app.damail.android.core.data.AppGraph
import app.damail.android.core.data.session.SessionState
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

    val workerFactory: WorkerFactory = NewMailWorkerFactory(::checker)

    private fun checker() = NewMailChecker(
        inbox = { graph.settingsRepository().inbox() },
        states = graph.newMailStates(),
        notifier = notifier,
        user = { graph.sessionStore.current()?.let { "${it.serverUrl}#${it.userId}" } },
        enabled = { graph.settingsStore.settings.first().notifications },
        isForeground = isForeground,
    )

    fun start() {
        graph.appScope.launch {
            withContext(Dispatchers.IO) { notifier.ensureChannel() }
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
}

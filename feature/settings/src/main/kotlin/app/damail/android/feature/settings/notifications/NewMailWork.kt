package app.damail.android.feature.settings.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.damail.android.core.data.session.SessionState
import java.util.concurrent.TimeUnit

/** What the background check should be doing, derived from the session and the settings switch. */
enum class BackgroundPlan {
    /** Keep the periodic check scheduled. */
    Schedule,

    /** Stop it and forget its notifications and baseline. */
    Cancel,

    /** The session is not known yet; leave things as they are. */
    None,
}

fun backgroundPlan(session: SessionState, notificationsEnabled: Boolean): BackgroundPlan = when (session) {
    SessionState.Loading -> BackgroundPlan.None
    SessionState.SignedOut -> BackgroundPlan.Cancel
    is SessionState.SignedIn -> if (notificationsEnabled) BackgroundPlan.Schedule else BackgroundPlan.Cancel
}

interface WorkScheduler {
    fun schedule()

    fun cancel()
}

/** The periodic check: every 15 minutes (WorkManager's minimum), only with a network, one unique chain. */
class WorkManagerScheduler(private val context: Context) : WorkScheduler {
    override fun schedule() {
        val request =
            PeriodicWorkRequestBuilder<NewMailWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    companion object {
        const val WORK_NAME = "new_mail_check"
        const val INTERVAL_MINUTES = 15L
    }
}

class NewMailWorker(context: Context, params: WorkerParameters, private val checker: NewMailChecker) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (checker.run()) {
        CheckOutcome.Retry -> Result.retry()
        CheckOutcome.Done, CheckOutcome.Skipped -> Result.success()
    }
}

/** Builds [NewMailWorker]s with the app graph; installed through `Configuration.Provider` in the Application. */
class NewMailWorkerFactory(private val checker: () -> NewMailChecker) : WorkerFactory() {
    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
        if (workerClassName == NewMailWorker::class.java.name) NewMailWorker(appContext, workerParameters, checker()) else null
}

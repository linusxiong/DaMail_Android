package app.damail.android.feature.settings.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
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
        // A check a push asked for must not outlive the sign-out or the switch.
        WorkManager.getInstance(context).cancelUniqueWork(WorkManagerMailCheck.WORK_NAME)
    }

    companion object {
        const val WORK_NAME = "new_mail_check"
        const val INTERVAL_MINUTES = 15L
    }
}

/**
 * The check a push message asks for (ADR 0026): the same [NewMailWorker] as the periodic one, run once and expedited.
 * Pushes queue up one after another under one unique name, so a push that lands while a check is running still gets
 * its own check afterwards (the mail may have arrived after the running check read the inbox). Without expedited quota
 * it runs as ordinary work rather than not at all.
 */
class WorkManagerMailCheck(private val context: Context) : MailCheckTrigger {
    override fun checkNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request())
    }

    companion object {
        const val WORK_NAME = "new_mail_push_check"

        /** Marks a run a push asked for: it must not also run the push registration's health check (see [NewMailWorker]). */
        const val KEY_PUSH = "push"

        internal fun request(): OneTimeWorkRequest = OneTimeWorkRequestBuilder<NewMailWorker>()
            .setInputData(workDataOf(KEY_PUSH to true))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
    }
}

/**
 * One new-mail check. The periodic run also asks [healPush] to look at the push registration (a channel the server
 * deleted, a distributor that went away), which keeps it healthy within about 15 minutes even while the process stays
 * alive. A run a push asked for ([WorkManagerMailCheck.KEY_PUSH]) does not: that would repeat it on every mail.
 */
class NewMailWorker(
    context: Context,
    params: WorkerParameters,
    private val checker: NewMailChecker,
    private val healPush: () -> Unit = {},
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!inputData.getBoolean(WorkManagerMailCheck.KEY_PUSH, false)) healPush()
        return when (checker.run()) {
            CheckOutcome.Retry -> Result.retry()
            CheckOutcome.Done, CheckOutcome.Skipped -> Result.success()
        }
    }
}

/** Builds [NewMailWorker]s with the app graph; installed through `Configuration.Provider` in the Application. */
class NewMailWorkerFactory(private val checker: () -> NewMailChecker, private val healPush: () -> Unit = {}) : WorkerFactory() {
    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
        if (workerClassName == NewMailWorker::class.java.name) NewMailWorker(appContext, workerParameters, checker(), healPush) else null
}

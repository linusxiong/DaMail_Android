package app.damail.android.feature.settings.notifications

import android.content.Context
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class WorkManagerMailCheckTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        workManager = WorkManager.getInstance(context)
    }

    private fun infos() = workManager.getWorkInfosForUniqueWork(WorkManagerMailCheck.WORK_NAME).get()

    @Test
    fun `a push check is one expedited request that needs a network and may fall back to ordinary work`() {
        val request = WorkManagerMailCheck.request()
        assertTrue(request.workSpec.expedited)
        assertEquals(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST, request.workSpec.outOfQuotaPolicy)
        assertEquals(NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
        // The same worker as the 15-minute check: notification content, dedup and the foreground rule stay shared.
        assertEquals(NewMailWorker::class.java.name, request.workSpec.workerClassName)
    }

    @Test
    fun `a check is queued under its own unique name`() {
        WorkManagerMailCheck(context).checkNow()
        assertEquals(1, infos().size)
        assertEquals(emptyList<WorkInfo>(), workManager.getWorkInfosForUniqueWork(WorkManagerScheduler.WORK_NAME).get())
    }

    @Test
    fun `a second push is queued after the first rather than dropped or replacing it`() {
        val trigger = WorkManagerMailCheck(context)
        trigger.checkNow()
        trigger.checkNow()
        val infos = infos()
        assertEquals(2, infos.size)
        assertTrue(infos.none { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun `cancelling the background check also cancels a pending push check`() {
        WorkManagerMailCheck(context).checkNow()
        WorkManagerScheduler(context).cancel()
        assertTrue(infos().all { it.state == WorkInfo.State.CANCELLED })
    }
}

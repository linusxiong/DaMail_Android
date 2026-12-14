package app.damail.android.feature.settings.notifications

import android.content.Context
import androidx.work.Configuration
import androidx.work.NetworkType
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class WorkManagerSchedulerTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: WorkManagerScheduler

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        workManager = WorkManager.getInstance(context)
        scheduler = WorkManagerScheduler(context)
    }

    private fun infos() = workManager.getWorkInfosForUniqueWork(WorkManagerScheduler.WORK_NAME).get()

    @Test
    fun `schedules one unique periodic job every 15 minutes that needs a network`() {
        scheduler.schedule()
        val info = infos().single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(TimeUnit.MINUTES.toMillis(15), info.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
    }

    @Test
    fun `scheduling again keeps the existing job`() {
        scheduler.schedule()
        val first = infos().single().id
        scheduler.schedule()
        assertEquals(first, infos().single().id)
    }

    @Test
    fun `cancel stops the job`() {
        scheduler.schedule()
        scheduler.cancel()
        assertTrue(infos().all { it.state == WorkInfo.State.CANCELLED })
    }
}

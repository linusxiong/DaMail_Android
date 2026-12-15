package app.damail.android.feature.settings.notifications

import android.content.Context
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class NewMailWorkerTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private var heals = 0

    private object NoStates : NewMailStates {
        override suspend fun load(user: String): NewMailState? = null

        override suspend fun save(user: String, state: NewMailState, checkedAtMillis: Long) = Unit

        override suspend fun clear() = Unit

        override val lastCheckedAt: Flow<Long?> = flowOf(null)
    }

    private object SilentNotifier : NewMailNotifier {
        override fun canPost() = true

        override fun show(mail: List<NewMail>) = Unit

        override fun clearAll() = Unit
    }

    // Signed out: the check skips at once, so only the health check hook is under test.
    private fun checker() = NewMailChecker({ emptyList() }, NoStates, SilentNotifier, { null }, { true }, { false })

    private fun run(input: Data): ListenableWorker.Result {
        val worker =
            TestListenableWorkerBuilder<NewMailWorker>(context)
                .setWorkerFactory(NewMailWorkerFactory(::checker) { heals++ })
                .setInputData(input)
                .build()
        return runBlocking { worker.doWork() }
    }

    @Test
    fun `the periodic run asks the push registration to look at itself`() {
        assertEquals(ListenableWorker.Result.success(), run(Data.EMPTY))
        assertEquals(1, heals)
    }

    @Test
    fun `a run a push asked for does not, or every mail would trigger the health check`() {
        run(WorkManagerMailCheck.request().workSpec.input)
        assertEquals(0, heals)
    }

    @Test
    fun `the request a push enqueues carries the marker`() {
        assertEquals(true, WorkManagerMailCheck.request().workSpec.input.getBoolean(WorkManagerMailCheck.KEY_PUSH, false))
    }
}

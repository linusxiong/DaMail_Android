package app.damail.android.feature.settings.diagnostics

import app.damail.android.core.crash.ReportStatus
import app.damail.android.core.crash.SendPolicy
import app.damail.android.core.crash.UploadResult
import app.damail.android.feature.settings.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiagnosticsViewModelTest {
    @get:Rule val main = MainDispatcherRule(UnconfinedTestDispatcher())

    private val first = crashReport(id = "1".padStart(32, '0'), time = 1_000)
    private val second = crashReport(id = "2".padStart(32, '0'), time = 2_000)

    @Test
    fun `the list shows stored reports newest first and the standing choice`() = runTest {
        val t = TestReporter(listOf(first, second), SendPolicy.Never)
        t.reporter.start()
        val vm = DiagnosticsViewModel(t.reporter, this)
        val job = vm.state.onEach { }.launchIn(backgroundScope)
        advanceUntilIdle()
        assertEquals(listOf(second.id, first.id), vm.state.value.reports.map { it.id })
        assertEquals(SendPolicy.Never, vm.state.value.policy)
        job.cancel()
    }

    @Test
    fun `changing the choice is stored and clearing removes every report`() = runTest {
        val t = TestReporter(listOf(first, second))
        t.reporter.start()
        val vm = DiagnosticsViewModel(t.reporter, this)
        val job = vm.state.onEach { }.launchIn(backgroundScope)
        vm.setPolicy(SendPolicy.Always)
        advanceUntilIdle()
        assertEquals(SendPolicy.Always, t.prefs.policy)
        assertEquals(SendPolicy.Always, vm.state.value.policy)
        vm.clear()
        advanceUntilIdle()
        assertTrue(vm.state.value.reports.isEmpty())
        assertTrue(t.store.list().isEmpty())
        // Nothing was sent by any of this.
        assertTrue(t.uploader.uploaded.isEmpty())
        job.cancel()
    }

    @Test
    fun `a report page shows the redacted text, not the stored one`() = runTest {
        val t = TestReporter(listOf(first.copy(exceptions = first.exceptions.map { it.copy(message = "GET https://mail.example.com/x") })))
        t.reporter.start()
        val vm = ReportViewModel(t.reporter, first.id, this, UnconfinedTestDispatcher(testScheduler))
        val job = vm.state.onEach { }.launchIn(backgroundScope)
        advanceUntilIdle()
        val text = vm.state.first { it.text.isNotEmpty() }.text
        assertTrue(text, text.contains("GET <url>"))
        assertFalse(text.contains("example.com"))
        job.cancel()
    }

    @Test
    fun `send uploads that one report, marks it sent and raises a notice`() = runTest {
        val t = TestReporter(listOf(first, second))
        t.reporter.start()
        val vm = ReportViewModel(t.reporter, first.id, this, UnconfinedTestDispatcher(testScheduler))
        val job = vm.state.onEach { }.launchIn(backgroundScope)
        vm.send()
        advanceUntilIdle()
        assertEquals(listOf(first.id), t.uploader.uploaded.map { it.id })
        assertEquals(ReportStatus.Sent, vm.state.value.report?.status)
        assertEquals(Notice.Sent, vm.state.value.notice)
        assertFalse(vm.state.value.sending)
        vm.noticeShown()
        assertNull(vm.state.value.notice)
        job.cancel()
    }

    @Test
    fun `a failed send keeps the report and says so`() = runTest {
        val t = TestReporter(listOf(first))
        t.uploader.result = { UploadResult.Failed(503, "unavailable") }
        t.reporter.start()
        val vm = ReportViewModel(t.reporter, first.id, this, UnconfinedTestDispatcher(testScheduler))
        val job = vm.state.onEach { }.launchIn(backgroundScope)
        vm.send()
        advanceUntilIdle()
        assertEquals(Notice.Failed, vm.state.value.notice)
        assertEquals(ReportStatus.Kept, t.store.get(first.id)?.status)
        job.cancel()
    }

    @Test
    fun `delete removes the report`() = runTest {
        val t = TestReporter(listOf(first, second))
        t.reporter.start()
        val vm = ReportViewModel(t.reporter, first.id, this, UnconfinedTestDispatcher(testScheduler))
        val job = vm.state.onEach { }.launchIn(backgroundScope)
        vm.delete()
        advanceUntilIdle()
        assertNull(vm.state.value.report)
        assertEquals(listOf(second.id), t.store.list().map { it.id })
        job.cancel()
    }
}

package app.damail.android.core.crash

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The rule under test: nothing is uploaded until the user has said yes. */
class CrashReporterTest {
    private val store = CrashStore(File(tempDir(), "crashes"))
    private val prefs = FakePreferences()
    private val uploader = FakeUploader()

    private fun reporter(ingest: ExitInfoIngest? = null) = CrashReporter(
        store = store,
        uploader = uploader,
        prefs = prefs,
        ingest = ingest,
        redactor = Redactor(),
        io = kotlinx.coroutines.Dispatchers.Unconfined,
        clock = { 123L },
    )

    private fun saved(n: Int, status: ReportStatus = ReportStatus.New) =
        report(id = n.toString().padStart(32, '0'), time = 1_000L * n, status = status, message = "boom $n").also(store::save)

    private fun statuses() = store.list().associate { it.timeMillis / 1_000 to it.status }

    @Test
    fun `a new report only raises the prompt and uploads nothing`() = runTest {
        val newest = saved(2)
        saved(1)
        val reporter = reporter().also { it.start() }
        assertEquals(newest.id, reporter.prompt.first()?.id)
        assertTrue(uploader.uploaded.isEmpty())
        reporter.refresh()
        reporter.setPolicy(SendPolicy.Ask)
        assertTrue(uploader.uploaded.isEmpty())
        assertEquals(mapOf(2L to ReportStatus.New, 1L to ReportStatus.New), statuses())
    }

    @Test
    fun `yes uploads exactly the prompted report and marks it sent`() = runTest {
        saved(2)
        saved(1)
        val reporter = reporter().also { it.start() }
        val result = reporter.answerPrompt(send = true, remember = false)
        assertEquals(UploadResult.Sent("2".padStart(32, '0')), result)
        assertEquals(listOf("2".padStart(32, '0')), uploader.uploaded.map { it.id })
        // The older one was not shown, so it is kept, not sent.
        assertEquals(mapOf(2L to ReportStatus.Sent, 1L to ReportStatus.Kept), statuses())
        assertNull(reporter.prompt.first())
        assertEquals(SendPolicy.Ask, prefs.policy)
        assertEquals(123L, store.get("2".padStart(32, '0'))?.sentAtMillis)
    }

    @Test
    fun `no keeps the report on the device and uploads nothing`() = runTest {
        saved(1)
        val reporter = reporter().also { it.start() }
        assertNull(reporter.answerPrompt(send = false, remember = false))
        assertTrue(uploader.uploaded.isEmpty())
        assertEquals(mapOf(1L to ReportStatus.Kept), statuses())
        assertNull(reporter.prompt.first())
        assertEquals(SendPolicy.Ask, prefs.policy)
    }

    @Test
    fun `the answer can be remembered either way`() = runTest {
        saved(1)
        reporter().also { it.start() }.answerPrompt(send = true, remember = true)
        assertEquals(SendPolicy.Always, prefs.policy)

        saved(2)
        prefs.policy = SendPolicy.Ask
        reporter().also { it.start() }.answerPrompt(send = false, remember = true)
        assertEquals(SendPolicy.Never, prefs.policy)
    }

    @Test
    fun `always uploads new reports at start, never does not, and neither asks`() = runTest {
        saved(1)
        prefs.policy = SendPolicy.Always
        val always = reporter().also { it.start() }
        assertEquals(1, uploader.uploaded.size)
        assertEquals(mapOf(1L to ReportStatus.Sent), statuses())
        assertNull(always.prompt.first())

        uploader.uploaded.clear()
        saved(2)
        prefs.policy = SendPolicy.Never
        val never = reporter().also { it.start() }
        assertTrue(uploader.uploaded.isEmpty())
        assertEquals(ReportStatus.Kept, statuses().getValue(2))
        assertNull(never.prompt.first())
    }

    @Test
    fun `a failed upload keeps the report and a later manual send can succeed`() = runTest {
        saved(1)
        uploader.result = { UploadResult.Failed(503, "Service Unavailable") }
        val reporter = reporter().also { it.start() }
        assertEquals(UploadResult.Failed(503, "Service Unavailable"), reporter.answerPrompt(send = true, remember = false))
        assertEquals(mapOf(1L to ReportStatus.Kept), statuses())
        assertNull(reporter.prompt.first())

        uploader.result = { UploadResult.Sent(it.id) }
        assertTrue(reporter.send("1".padStart(32, '0')) is UploadResult.Sent)
        assertEquals(mapOf(1L to ReportStatus.Sent), statuses())
        assertEquals(2, uploader.uploaded.size)
    }

    @Test
    fun `a failed automatic upload stays new so the next start retries`() = runTest {
        saved(1)
        prefs.policy = SendPolicy.Always
        uploader.result = { UploadResult.Failed(null, "IOException") }
        reporter().start()
        assertEquals(mapOf(1L to ReportStatus.New), statuses())
        uploader.result = { UploadResult.Sent(it.id) }
        reporter().start()
        assertEquals(mapOf(1L to ReportStatus.Sent), statuses())
    }

    @Test
    fun `what is uploaded is the redacted report`() = runTest {
        // A stored report that predates a redaction rule: it is cleaned again on the way out.
        saved(1).also { store.save(it.copy(exceptions = listOf(ExceptionInfo("java.io.IOException", "GET https://mail.example.com/x")))) }
        val reporter = reporter().also { it.start() }
        reporter.answerPrompt(send = true, remember = false)
        assertEquals("GET <url>", uploader.uploaded.single().exceptions.single().message)
        assertFalse(reporter.text(store.list().single()).contains("example.com"))
    }

    @Test
    fun `reports found in the exit history join the list and are asked about`() = runTest {
        val record = ExitRecord(5_000, 9, ExitRecord.NATIVE, "crash", 100) { null }
        val ingest = ExitInfoIngest({ listOf(record) }, store, prefs, testBuilder(), { 0 })
        val reporter = reporter(ingest).also { it.start() }
        assertEquals(CrashKind.Native, reporter.prompt.first()?.kind)
        assertTrue(uploader.uploaded.isEmpty())
    }

    @Test
    fun `delete and clear update the list`() = runTest {
        saved(1)
        saved(2)
        val reporter = reporter().also { it.start() }
        reporter.delete("1".padStart(32, '0'))
        assertEquals(1, reporter.reports.value.size)
        reporter.clear()
        assertTrue(reporter.reports.value.isEmpty())
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `an upload the user agreed to finishes even when the caller is cancelled`() = runTest {
        saved(1)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = FakeUploader()
        val slowReporter =
            CrashReporter(store, { r ->
                gate.await()
                slow.upload(r)
            }, prefs, null, Redactor(), kotlinx.coroutines.Dispatchers.Unconfined, clock = { 5L })
        slowReporter.start()
        val job =
            launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { slowReporter.answerPrompt(send = true, remember = false) }
        job.cancel()
        gate.complete(Unit)
        job.join()
        assertEquals(1, slow.uploaded.size)
        assertEquals(ReportStatus.Sent, store.list().single().status)
        assertNull(slowReporter.prompt.first())
    }

    @Test
    fun `a disabled uploader keeps the report`() = runTest {
        saved(1)
        uploader.result = { UploadResult.Disabled }
        val reporter = reporter().also { it.start() }
        assertEquals(UploadResult.Disabled, reporter.answerPrompt(send = true, remember = false))
        assertEquals(ReportStatus.Kept, store.list().single().status)
    }
}

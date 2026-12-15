package app.damail.android.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExitInfoIngestTest {
    private val store = CrashStore(File(tempDir(), "crashes"))
    private val prefs = FakePreferences()
    private var records = emptyList<ExitRecord>()
    private var baseline = 1_000L

    private fun ingest() = ExitInfoIngest({ records }, store, prefs, testBuilder(), { baseline })

    private fun exit(time: Long, pid: Int, reason: Int, description: String? = "d", trace: ByteArray? = null) =
        ExitRecord(timestamp = time, pid = pid, reason = reason, description = description, importance = 100, trace = { trace })

    @Test
    fun `a native crash and an anr become reports once each`() {
        records = listOf(
            exit(5_000, 11, ExitRecord.NATIVE, "crash_dump signal 6"),
            exit(7_000, 12, ExitRecord.ANR, "user request after error: Input dispatching timed out"),
        )
        val added = ingest().run()
        assertEquals(listOf(CrashKind.Native, CrashKind.Anr), added.map { it.kind })
        assertEquals(listOf(5_000L, 7_000L), added.map { it.timeMillis })
        assertEquals(7_000L, prefs.lastExitTimestamp)
        // The same history on the next start: nothing new.
        assertTrue(ingest().run().isEmpty())
        assertEquals(2, store.list().size)
    }

    @Test
    fun `a jvm crash the handler already recorded is not reported again`() {
        val fromHandler = report(id = "c".repeat(32), time = 10_000, pid = 77)
        store.save(fromHandler)
        records = listOf(exit(10_900, 77, ExitRecord.CRASH))
        assertTrue(ingest().run().isEmpty())
        assertEquals(listOf(fromHandler), store.list())
        assertEquals(10_900L, prefs.lastExitTimestamp)
    }

    @Test
    fun `a jvm crash without a handler report is kept as a fallback`() {
        records = listOf(exit(10_900, 77, ExitRecord.CRASH, "crash"))
        val added = ingest().run()
        assertEquals(1, added.size)
        assertEquals(CrashKind.Jvm, added.single().kind)
        assertEquals(77, added.single().pid)
    }

    @Test
    fun `same time but another pid is a different crash`() {
        store.save(report(id = "c".repeat(32), time = 10_000, pid = 77))
        records = listOf(exit(10_100, 78, ExitRecord.CRASH))
        assertEquals(1, ingest().run().size)
    }

    @Test
    fun `same pid long ago is a different crash`() {
        store.save(report(id = "c".repeat(32), time = 10_000, pid = 77))
        records = listOf(exit(10_000 + ExitInfoIngest.SAME_CRASH_WINDOW_MILLIS + 1, 77, ExitRecord.CRASH))
        assertEquals(1, ingest().run().size)
    }

    @Test
    fun `native and anr exits are never dropped as duplicates of a handler report`() {
        store.save(report(id = "c".repeat(32), time = 10_000, pid = 77))
        records = listOf(exit(10_100, 77, ExitRecord.NATIVE), exit(10_200, 77, ExitRecord.ANR))
        assertEquals(2, ingest().run().size)
    }

    @Test
    fun `exits before the baseline or before the last processed one are ignored`() {
        records = listOf(exit(900, 1, ExitRecord.NATIVE), exit(1_000, 2, ExitRecord.NATIVE))
        assertTrue(ingest().run().isEmpty())
        assertEquals(0L, prefs.lastExitTimestamp)

        prefs.lastExitTimestamp = 20_000
        records = listOf(exit(19_999, 3, ExitRecord.ANR), exit(20_000, 4, ExitRecord.ANR), exit(20_001, 5, ExitRecord.ANR))
        assertEquals(listOf(5), ingest().run().map { it.pid })
    }

    @Test
    fun `other exit reasons are not crashes`() {
        records = listOf(exit(5_000, 1, 10), exit(5_001, 2, 3))
        assertTrue(ingest().run().isEmpty())
    }

    @Test
    fun `the anr trace becomes the report text and the main thread frames`() {
        val trace = """
            ----- pid 12 at 2027-01-15 08:00:00 -----
            Cmd line: app.damail.android.debug

            "main" prio=5 tid=1 Sleeping
              | group="main" sCount=1
              at java.lang.Thread.sleep(Native method)
              - sleeping on <0x0a1b2c3d> (a java.lang.Object)
              at java.lang.Thread.sleep(Thread.java:450)
              at app.damail.android.crash.Freeze.run(Freeze.kt:9)

            "Signal Catcher" daemon prio=10 tid=2 Runnable
              at a.B.c(B.java:1)
        """.trimIndent().toByteArray()
        records = listOf(exit(5_000, 12, ExitRecord.ANR, "Input dispatching timed out for https://mail.example.com", trace))
        val r = ingest().run().single()
        assertEquals("ApplicationNotResponding", r.exceptions.single().type)
        assertEquals("Input dispatching timed out for <url>", r.exceptions.single().message)
        assertEquals(
            listOf("java.lang.Thread.sleep", "java.lang.Thread.sleep", "app.damail.android.crash.Freeze.run"),
            r.exceptions.single().frames.map { "${it.module}.${it.function}" },
        )
        assertTrue(r.exceptions.single().frames[0].native)
        assertEquals(9, r.exceptions.single().frames[2].line)
        assertTrue(r.trace!!.contains("\"Signal Catcher\""))
        assertEquals("main", r.thread)
    }

    @Test
    fun `an unreadable trace still gives a report`() {
        records = listOf(exit(5_000, 12, ExitRecord.NATIVE, "crash", byteArrayOf(0, 1, 2, 3, 0, 5)))
        val r = ingest().run().single()
        assertEquals("NativeCrash", r.exceptions.single().type)
        assertEquals(null, r.trace)
    }
}

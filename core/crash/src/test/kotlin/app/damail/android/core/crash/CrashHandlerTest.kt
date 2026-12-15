package app.damail.android.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CrashHandlerTest {
    private val dir = File(tempDir(), "crashes")
    private val store = CrashStore(dir)
    private val chained = ArrayList<Throwable>()
    private val previous = Thread.UncaughtExceptionHandler { _, e -> chained += e }

    @Test
    fun `the report is on disk before the previous handler runs, and the previous handler still gets the exception`() {
        var onDiskWhenChained = -1
        val observing = Thread.UncaughtExceptionHandler { _, e ->
            onDiskWhenChained = store.list().size
            chained += e
        }
        val error = IllegalStateException("crash at https://mail.example.com/x")
        CrashHandler(store, testBuilder(), observing).uncaughtException(Thread.currentThread(), error)
        assertEquals(1, onDiskWhenChained)
        assertEquals(listOf<Throwable>(error), chained)
        val saved = store.list().single()
        assertEquals("crash at <url>", saved.exceptions.single().message)
        assertEquals(ReportStatus.New, saved.status)
    }

    @Test
    fun `a failing store or builder never stops the previous handler`() {
        val brokenStore = CrashStore(File(tempDir(), "file").also { it.writeText("not a directory") })
        val error = RuntimeException("x")
        CrashHandler(brokenStore, testBuilder(), previous).uncaughtException(Thread.currentThread(), error)
        assertSame(error, chained.single())

        chained.clear()
        val brokenBuilder = ReportBuilder(testConfig, Redactor(), device = { error("no device") })
        CrashHandler(store, brokenBuilder, previous).uncaughtException(Thread.currentThread(), error)
        assertSame(error, chained.single())
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `a failing debug log and a missing previous handler are tolerated`() {
        val error = RuntimeException("x")
        CrashHandler(store, testBuilder(), null) { error("log failed") }.uncaughtException(Thread.currentThread(), error)
        assertEquals(1, store.list().size)
    }

    @Test
    fun `only the first of several simultaneous crashes is recorded, all are passed on`() {
        val handler = CrashHandler(store, testBuilder(), previous)
        handler.uncaughtException(Thread.currentThread(), RuntimeException("1"))
        handler.uncaughtException(Thread.currentThread(), RuntimeException("2"))
        assertEquals(1, store.list().size)
        assertEquals(2, chained.size)
    }

    @Test
    fun `a handler that throws does not escape`() {
        val throwing = Thread.UncaughtExceptionHandler { _, _ -> error("previous failed") }
        CrashHandler(store, testBuilder(), throwing).uncaughtException(Thread.currentThread(), RuntimeException("x"))
        assertEquals(1, store.list().size)
    }
}

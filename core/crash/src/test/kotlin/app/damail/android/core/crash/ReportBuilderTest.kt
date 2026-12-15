package app.damail.android.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ReportBuilderTest {
    private val builder = testBuilder()

    @Test
    fun `a report carries version, build, device, locale, time, thread and the full cause chain`() {
        val cause = IllegalArgumentException("inner")
        val thrown = IllegalStateException("outer", cause)
        val r = builder.fromThrowable(Thread.currentThread(), thrown, nowMillis = 1_800_000_000_000L, pid = 4242)
        assertEquals(CrashKind.Jvm, r.kind)
        assertEquals(ReportStatus.New, r.status)
        assertEquals(32, r.id.length)
        assertEquals("0.1.0", r.app.versionName)
        assertEquals(7L, r.app.versionCode)
        assertEquals("release", r.app.buildType)
        assertEquals(testDevice, r.device)
        assertEquals("zh-CN", r.locale)
        assertEquals(1_800_000_000_000L, r.timeMillis)
        assertEquals(4242, r.pid)
        assertEquals(Thread.currentThread().name, r.thread)
        assertEquals(listOf("java.lang.IllegalStateException", "java.lang.IllegalArgumentException"), r.exceptions.map { it.type })
        assertEquals("outer", r.exceptions[0].message)
        assertTrue(r.exceptions[0].frames.first().module!!.contains("ReportBuilderTest"))
        assertTrue(r.exceptions[0].frames.first().line > 0)
    }

    @Test
    fun `messages with the server address are redacted in the stored report`() {
        val e = IOException("Unable to resolve host \"mail.example.com\" for https://mail.example.com/api/v1/threads (alice@example.com)")
        val r = builder.fromThrowable(null, e, pid = 1)
        val message = r.exceptions.single().message!!
        assertFalse(message, message.contains("example.com"))
        assertEquals("Unable to resolve host \"<host>\" for <url> (<email>)", message)
        assertNull(r.thread)
    }

    @Test
    fun `a cause cycle and a long chain are cut`() {
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)
        assertEquals(2, builder.fromThrowable(null, a, pid = 1).exceptions.size)

        var chain: Throwable = RuntimeException("0")
        repeat(30) { chain = RuntimeException("n$it", chain) }
        assertEquals(ReportBuilder.MAX_CHAIN, builder.fromThrowable(null, chain, pid = 1).exceptions.size)
    }

    @Test
    fun `huge messages and deep stacks are capped`() {
        var depth = 0
        fun recurse(n: Int): Nothing = if (n > 0) recurse(n - 1) else throw RuntimeException("x ".repeat(50_000))
        val thrown = try {
            recurse(300)
        } catch (t: RuntimeException) {
            depth = t.stackTrace.size
            t
        }
        val r = builder.fromThrowable(null, thrown, pid = 1)
        assertTrue(depth > ReportBuilder.MAX_FRAMES)
        assertEquals(ReportBuilder.MAX_FRAMES, r.exceptions.single().frames.size)
        assertTrue(r.exceptions.single().message!!.length <= MAX_MESSAGE)
    }

    @Test
    fun `a throwable whose message throws still gives a report`() {
        val bad = object : RuntimeException() {
            override val message: String get() = error("no message for you")
        }
        val r = builder.fromThrowable(null, bad, pid = 1)
        assertNull(r.exceptions.single().message)
    }

    @Test
    fun `text lists header, exception and causes the way a stack trace reads`() {
        val r = report(message = "boom", frames = listOf(StackFrame("app.damail.android.Foo", "bar", "Foo.kt", 12, native = false)))
            .let {
                it.copy(
                    exceptions =
                    it.exceptions +
                        ExceptionInfo("java.io.IOException", "disk", listOf(StackFrame("java.io.File", "read", null, 0, native = true))),
                )
            }
        val text = ReportText.format(r)
        val expected = """
            DaMail 0.1.0 (7) release
            Android 13 (API 33)
            Device: Acme Phone 1 (arm64-v8a)
            Locale: zh-CN
            Time: 2027-01-15T08:00:00Z
            Type: crash
            Thread: main

            java.lang.IllegalStateException: boom
            ${"\t"}at app.damail.android.Foo.bar(Foo.kt:12)
            Caused by: java.io.IOException: disk
            ${"\t"}at java.io.File.read(Native Method)
        """.trimIndent() + "\n"
        assertEquals(expected, text)
    }

    @Test
    fun `native and anr reports print the system reason and trace instead of frames`() {
        val r = report(
            kind = CrashKind.Anr,
            type = "ApplicationNotResponding",
            message = "m",
            trace = "\"main\" prio=5\n  at a.B.c(B.java:1)",
        )
            .copy(exit = "user request after error: Input dispatching timed out; importance=100")
        val text = ReportText.format(r)
        assertTrue(text.contains("Type: ANR"))
        assertTrue(text.contains("user request after error: Input dispatching timed out; importance=100\n\"main\" prio=5"))
        assertFalse(text.contains("Caused by"))
        assertEquals("ANR", r.title)
    }

    @Test
    fun `redacting a stored report again is harmless and strips what an older rule missed`() {
        val r = report(message = "GET https://mail.example.com/x failed")
        val once = r.redacted(Redactor())
        assertEquals("GET <url> failed", once.exceptions.single().message)
        assertEquals(once, once.redacted(Redactor()))
    }
}

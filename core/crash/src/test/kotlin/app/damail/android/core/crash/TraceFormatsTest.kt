package app.damail.android.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Builds protobuf messages the way the tombstone writer does. */
private class Msg {
    val out = ByteArrayOutputStream()

    private fun varint(value: Long) {
        var v = value
        while (v and 0x7f.inv().toLong() != 0L) {
            out.write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    fun int(field: Int, value: Long) = apply {
        varint((field shl 3).toLong())
        varint(value)
    }

    fun bytes(field: Int, data: ByteArray) = apply {
        varint(((field shl 3) or 2).toLong())
        varint(data.size.toLong())
        out.write(data)
    }

    fun str(field: Int, s: String) = bytes(field, s.toByteArray())

    fun msg(field: Int, init: Msg.() -> Unit) = bytes(field, Msg().apply(init).out.toByteArray())

    fun build(): ByteArray = out.toByteArray()
}

class TraceFormatsTest {
    private fun tombstone(): ByteArray = Msg().apply {
        int(1, 1) // arch
        str(2, "acme/phone/fingerprint")
        int(5, 100)
        int(6, 101)
        msg(10) {
            int(1, 6)
            str(2, "SIGABRT")
            int(3, -6)
            str(4, "SI_TKILL")
        }
        str(14, "abort msg")
        msg(15) { str(1, "cause text") }
        msg(16) {
            int(1, 102)
            msg(2) {
                int(1, 102)
                str(2, "RenderThread")
                msg(4) {
                    int(1, 0x10)
                    str(6, "/system/lib64/libhwui.so")
                }
            }
        }
        msg(16) {
            int(1, 101)
            msg(2) {
                int(1, 101)
                str(2, "main")
                msg(4) {
                    int(1, 0x5a1b4)
                    str(4, "abort")
                    int(5, 164)
                    str(6, "/apex/com.android.runtime/lib64/bionic/libc.so")
                }
                msg(4) {
                    int(1, 0x1000)
                    str(6, "/data/app/base.apk")
                }
            }
        }
        // Parts of a real tombstone that must never reach a report.
        msg(17) { str(3, "/data/user/0/app.damail.android/files/secret-mapping") }
        msg(18) {
            str(1, "main")
            msg(2) { str(2, "GET https://mail.example.com/api token=sekrit") }
        }
    }.build()

    @Test
    fun `a tombstone becomes signal, abort message, causes and the crashing thread's backtrace`() {
        val parsed = NativeTombstone.parse(tombstone())!!
        val expected = """
            pid: 100, tid: 101, name: main
            Signal 6 (SIGABRT), code -6 (SI_TKILL)
            Abort message: abort msg
            Cause: cause text
            backtrace:
                #00 pc 000000000005a1b4  /apex/com.android.runtime/lib64/bionic/libc.so (abort+164)
                #01 pc 0000000000001000  /data/app/base.apk
        """.trimIndent() + "\n"
        assertEquals(expected, parsed.text)
        assertEquals("SIGABRT", parsed.type)
        assertEquals("Signal 6 (SIGABRT), code -6 (SI_TKILL): abort msg", parsed.message)
        assertEquals("main", parsed.thread)
        assertEquals(listOf("abort", null), parsed.frames.map { it.function })
        assertTrue(parsed.frames.all { it.native })
    }

    @Test
    fun `logs and memory maps in a tombstone are not copied`() {
        val text = NativeTombstone.parse(tombstone())!!.text
        assertFalse(text.contains("sekrit"))
        assertFalse(text.contains("mail.example.com"))
        assertFalse(text.contains("secret-mapping"))
        assertFalse(text.contains("fingerprint"))
    }

    @Test
    fun `a truncated tombstone gives what came before the cut`() {
        val full = tombstone()
        val cut = full.copyOf(full.size / 2)
        val parsed = NativeTombstone.parse(cut)
        assertNotNull(parsed)
        assertTrue(parsed!!.text.contains("Signal 6 (SIGABRT)"))
        // Cut in the very first bytes: nothing usable.
        assertNull(NativeTombstone.parse(full.copyOf(3)))
    }

    @Test
    fun `text and garbage are not tombstones`() {
        assertNull(NativeTombstone.parse("*** *** *** *** ***\npid: 1\n".toByteArray()))
        assertNull(NativeTombstone.parse(ByteArray(0)))
        assertNull(NativeTombstone.parse(byteArrayOf(0x7f, 0x7f, 0x7f, 0x7f)))
    }

    @Test
    fun `anr main thread frames keep java order and native markers`() {
        val text = """
            "Signal Catcher" daemon prio=10 tid=2 Runnable
              at wrong.Thread.first(Wrong.java:1)

            "main" prio=5 tid=1 Native
              | sysTid=12 nice=-10
              at android.os.MessageQueue.nativePollOnce(Native method)
              at android.os.MessageQueue.next(MessageQueue.java:335)
              at com.example.Foo${'$'}bar.run(Foo.kt:10)
              at x.Y.z(Unknown Source)

            "RenderThread" prio=7 tid=3
              at wrong.Thread.second(Wrong.java:2)
        """.trimIndent()
        val frames = TraceText.mainThreadFrames(text)
        assertEquals(
            listOf("android.os.MessageQueue.nativePollOnce", "android.os.MessageQueue.next", "com.example.Foo${'$'}bar.run", "x.Y.z"),
            frames.map { "${it.module}.${it.function}" },
        )
        assertEquals(listOf(true, false, false, false), frames.map { it.native })
        assertEquals(listOf(0, 335, 10, 0), frames.map { it.line })
        assertEquals(listOf(null, "MessageQueue.java", "Foo.kt", null), frames.map { it.file })
    }

    @Test
    fun `an anr dump is cut down to the process line and the thread stacks`() {
        val raw = """
            ----- pid 12 at 2027-01-15 08:00:00 -----
            Cmd line: app.damail.android
            Build fingerprint: 'acme/phone/x'
            Dumping registered class loaders
            #0 dalvik.system.PathClassLoader: [/data/app/~~x==/base.apk]
            Dumping cumulative Gc timings
            MarkingPhase:	Sum: 6.452ms Avg: 6.452ms
            DALVIK THREADS (2):
            "main" prio=5 tid=1 Sleeping
              | group="main" sCount=1
              | sysTid=12 nice=-10
              at java.lang.Thread.sleep(Native method)
              - sleeping on <0x0a1b2c3d> (a java.lang.Object)

            "Signal Catcher" daemon prio=10 tid=2 Runnable
              | state=R
              native: #00 pc 0000000000001000  /apex/libc.so (read+5)
            ----- end 12 -----
        """.trimIndent()
        val cut = TraceText.condenseAnr(raw)
        val expected = """
            ----- pid 12 at 2027-01-15 08:00:00 -----
            Cmd line: app.damail.android
            DALVIK THREADS (2):
            "main" prio=5 tid=1 Sleeping
              at java.lang.Thread.sleep(Native method)
              - sleeping on <0x0a1b2c3d> (a java.lang.Object)

            "Signal Catcher" daemon prio=10 tid=2 Runnable
              native: #00 pc 0000000000001000  /apex/libc.so (read+5)
            ----- end 12 -----
        """.trimIndent()
        assertEquals(expected, cut)
        assertEquals(listOf("java.lang.Thread.sleep"), TraceText.fromAnr(raw.toByteArray())!!.frames.map { "${it.module}.${it.function}" })
        // The main thread moves to the front when other threads come first.
        val reordered = TraceText.condenseAnr(
            "----- pid 1 at x -----\nCmd line: a\nDALVIK THREADS (2):\n\"Signal Catcher\" tid=6\n  at a.B.c(B.java:1)\n\n" +
                "\"main\" prio=5 tid=1 Sleeping\n  | x\n  at d.E.f(E.java:2)\n\n\"Other\" tid=9\n  at g.H.i(H.java:3)\n----- end 1 -----",
        )
        assertEquals(
            "----- pid 1 at x -----\nCmd line: a\nDALVIK THREADS (2):\n\"main\" prio=5 tid=1 Sleeping\n  at d.E.f(E.java:2)\n\n" +
                "\"Signal Catcher\" tid=6\n  at a.B.c(B.java:1)\n\n\"Other\" tid=9\n  at g.H.i(H.java:3)\n----- end 1 -----",
            reordered,
        )
        // No thread section: kept as is.
        assertEquals("just text", TraceText.condenseAnr("just text"))
    }

    @Test
    fun `binary data is not treated as a text trace`() {
        assertNull(TraceText.fromAnr(ByteArray(600) { (it % 7).toByte() }))
        assertNull(TraceText.fromAnr(ByteArray(0)))
    }
}

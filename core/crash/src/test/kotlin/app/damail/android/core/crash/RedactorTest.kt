package app.damail.android.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactorTest {
    private val redactor = Redactor()

    private fun text(s: String) = redactor.text(s).orEmpty()

    @Test
    fun `urls with the server address are removed whole`() {
        assertEquals("Failed: <url>", text("Failed: https://mail.example.com:8787/api/v1/threads?cursor=abc123"))
        assertEquals("GET <url> failed", text("GET http://192.0.2.10:18787/api/auth/status failed"))
        assertEquals("opened <url>", text("opened content://app.damail.android.reader.fileprovider/attachments/1-0/a.pdf"))
        assertEquals("(see <url>).", text("(see https://mail.example.com/x)."))
        assertEquals("<url>", text("wss://mail.example.com/api/v1/events"))
    }

    @Test
    fun `a host name without a scheme is removed`() {
        assertEquals(
            "Unable to resolve host \"<host>\": No address associated with hostname",
            text("Unable to resolve host \"mail.example.com\": No address associated with hostname"),
        )
        assertEquals("to <host> timed out", text("to mail.example.com:443 timed out"))
        assertEquals("<host>", text("damail.local"))
        assertEquals("<host>", text("MAIL.Example.COM"))
        assertEquals(
            "<host>/<ip> (port 443) from /<ip> (port 5555)",
            text("mail.example.com/203.0.113.7 (port 443) from /10.0.2.16 (port 5555)"),
        )
    }

    @Test
    fun `code identifiers are not mistaken for hosts`() {
        listOf(
            "java.net.UnknownHostException: failed",
            "kotlinx.coroutines.JobCancellationException",
            "app.damail.android.core.data.session.SessionRepository",
            "libc.so (abort+164)",
            "build.gradle.kts",
            "Foo::bar at 12:30:45",
            "Attempt to invoke virtual method 'java.lang.String app.damail.android.Foo.getName()' on a null object reference",
        ).forEach { assertEquals(it, text(it)) }
    }

    @Test
    fun `stack frames in a trace dump are code, not hosts or tokens`() {
        val trace = """
            "main" prio=5 tid=1 Sleeping
              at com.android.internal.os.RuntimeInit${'$'}MethodAndArgsCaller.run(RuntimeInit.java:548)
              at a.b.Foo.work(Foo.kt:3)
              native: #00 pc 00000000000b76c5  /apex/com.android.runtime/lib64/bionic/libc.so (read+5) (BuildId: 0123456789abcdef0123456789abcdef01234567)
                #01 pc 0000000000001000  /data/app/base.apk
        """.trimIndent()
        assertEquals(trace, text(trace))
        // ... but a prose line between the frames is still cleaned.
        assertEquals(
            "at a.B.c(B.java:1)\nfailed for <host> now\nat a.B.d(B.java:2)",
            text("at a.B.c(B.java:1)\nfailed for mail.example.com now\nat a.B.d(B.java:2)"),
        )
        // A secret inside a frame line goes anyway.
        assertEquals("at a.B.c(token=<token>)", text("at a.B.c(token=abc123)"))
    }

    @Test
    fun `e-mail addresses are removed`() {
        assertEquals("from <email> to <email>", text("from alice@example.com to bob.smith+tag@mail.example.co.uk"))
        assertEquals("mailto:<email>?subject=hi", text("mailto:alice@local.test?subject=hi"))
        // Object identity strings are not addresses.
        assertEquals("java.lang.Object@4f2410ac", text("java.lang.Object@4f2410ac"))
    }

    @Test
    fun `ip addresses are removed`() {
        assertEquals("connect to <ip> failed", text("connect to 10.0.2.2:18787 failed"))
        assertEquals("<ip>", text("203.0.113.254"))
        assertEquals("peer <ip>, <ip> and <ip>", text("peer 2001:db8::1, fe80::1 and 2001:0db8:85a3:0000:0000:8a2e:0370:7334"))
        assertEquals("loopback <ip>", text("loopback ::1"))
        assertEquals("at 12:30:45 on 1.2.3", text("at 12:30:45 on 1.2.3"))
    }

    @Test
    fun `cookies and authorization headers are removed`() {
        assertEquals(
            "Cookie: <token>\nnext line",
            text("Cookie: dm_session=abc123; CF_Authorization=eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJ4In0.c2ln\nnext line"),
        )
        assertEquals("Set-Cookie: <token>", text("Set-Cookie: dm_session=abc123; Path=/; HttpOnly"))
        assertEquals("Authorization: <token>", text("Authorization: Bearer abcdef1234567890"))
        assertEquals("sent Bearer <token> twice Basic <token>", text("sent Bearer abcdef1234567890 twice Basic dXNlcjpwYXNz"))
        assertEquals("got dm_session=<token> and CF_Authorization=<token>", text("got dm_session=abc123 and CF_Authorization=zzz999."))
        assertEquals("cf-access-client-secret: <token>", text("cf-access-client-secret: 0123456789abcdef"))
    }

    @Test
    fun `tokens passwords and json secrets are removed`() {
        assertEquals(
            """{"password":"<token>","token":"<token>","name":"x"}""",
            text("""{"password":"hunter2","token":"abc.def","name":"x"}"""),
        )
        assertEquals("api_key=<token> and secret: <token>", text("api_key=sk-12345 and secret: s3cr3t"))
        assertEquals("jwt <token> end", text("jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0.dBjftJeZ4CVPmB92K27uhbUJU1p1r end"))
        assertEquals("id <token>", text("id " + "0123456789abcdef0123456789abcdef0123456789"))
    }

    @Test
    fun `a serialization error does not leak the response body`() {
        val message = """Unexpected JSON token at offset 12: Expected '}'. JSON input: {"subject":"Re: invoice","from":"x"}"""
        val out = text(message)
        assertFalse(out.contains("invoice"))
        assertTrue(out.endsWith("JSON input: <omitted>"))
    }

    @Test
    fun `known values such as the configured host are removed wherever they appear`() {
        val known = Redactor { listOf("srv-01", "x") }
        assertEquals("lost <host> twice <host>.", known.text("lost srv-01 twice SRV-01."))
        // Inside a longer word or too short to be meaningful: left alone.
        assertEquals("srv-012 x", known.text("srv-012 x"))
    }

    @Test
    fun `redacting twice changes nothing`() {
        val samples = listOf(
            "GET https://mail.example.com/api?token=abc failed for alice@example.com from 10.0.0.1 via mail.example.com",
            "Cookie: dm_session=abc123",
            "Bearer abcdefghijkl and ${"a1".repeat(20)}",
        )
        samples.forEach { assertEquals(text(it), text(text(it))) }
    }

    @Test
    fun `code mode keeps package names but still removes secrets`() {
        assertEquals("app.damail.android.MainActivity", redactor.code("app.damail.android.MainActivity"))
        assertEquals("lambda\$token=<token>", redactor.code("lambda\$token=abc123"))
    }

    @Test
    fun `input is capped before matching`() {
        val huge = "a b ".repeat(300_000)
        assertTrue(redactor.text(huge)!!.length <= 200_000)
    }
}

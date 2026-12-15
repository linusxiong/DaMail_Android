package app.damail.android.core.crash

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SentryEnvelopeTest {
    private val dsn = Dsn.parse(testConfig.dsn)!!
    private val sentAt = Instant.parse("2027-01-15T08:00:05Z")

    private val twoLevel = report(
        id = "0123456789abcdef0123456789abcdef",
        type = "java.lang.IllegalStateException",
        message = "outer",
        frames = listOf(
            StackFrame("app.damail.android.MainActivity", "onCreate", "MainActivity.kt", 21),
            StackFrame("android.app.Activity", "performCreate", "Activity.java", 8305),
        ),
    ).let {
        it.copy(
            exceptions =
            it.exceptions +
                ExceptionInfo("java.io.IOException", "disk", listOf(StackFrame("java.io.File", "read", null, 0, native = true))),
        )
    }

    @Test
    fun `dsn parts and the endpoint`() {
        val d = Dsn.parse("https://0123456789abcdef0123456789abcdef@glitch.example.com/30550")!!
        assertEquals("0123456789abcdef0123456789abcdef", d.publicKey)
        assertEquals("https://glitch.example.com/api/30550/envelope/", d.envelopeUrl)
        assertEquals("http://127.0.0.1:8080/api/42/envelope/", Dsn.parse("http://k@127.0.0.1:8080/42")!!.envelopeUrl)
        listOf("", "  ", "not a dsn", "https://app.glitchtip.com/30550", "https://@app.glitchtip.com/30550", "ftp://k@host/1").forEach {
            assertNull(it, Dsn.parse(it))
        }
        assertNull(Dsn.parse(null))
    }

    @Test
    fun `auth header names the key and the client`() {
        assertEquals(
            "Sentry sentry_version=7, sentry_key=0123456789abcdef, sentry_client=damail-android/0.1.0",
            SentryEnvelope.authHeader(dsn, testConfig),
        )
    }

    @Test
    fun `envelope is header line, item header with the payload length, payload`() {
        val bytes = SentryEnvelope.serialize(twoLevel, testConfig, dsn, sentAt)
        val text = bytes.toString(Charsets.UTF_8)
        assertTrue(text.endsWith("\n"))
        val (header, itemHeader, payload) = text.removeSuffix("\n").split("\n")
        assertEquals(
            """{"event_id":"0123456789abcdef0123456789abcdef","sent_at":"2027-01-15T08:00:05Z",""" +
                """"dsn":"https://0123456789abcdef@glitch.example.com/42","sdk":{"name":"damail.crash","version":"0.1.0"}}""",
            header,
        )
        val item = Json.parseToJsonElement(itemHeader).jsonObject
        assertEquals("event", item.getValue("type").jsonPrimitive.content)
        assertEquals("application/json", item.getValue("content_type").jsonPrimitive.content)
        assertEquals(payload.toByteArray().size, item.getValue("length").jsonPrimitive.content.toInt())
        assertFalse("payload is one line", payload.contains('\n'))
    }

    @Test
    fun `the event json has the golden shape`() {
        val payload = SentryEnvelope.serialize(twoLevel, testConfig, dsn, sentAt).toString(Charsets.UTF_8).lines()[2]
        val expected = """
            {"event_id":"0123456789abcdef0123456789abcdef","timestamp":"2027-01-15T08:00:00Z","platform":"java","level":"fatal",
            "release":"app.damail.android@0.1.0+7","dist":"7","environment":"release",
            "sdk":{"name":"damail.crash","version":"0.1.0"},
            "exception":{"values":[
            {"type":"IOException","module":"java.io","value":"disk","mechanism":{"type":"UncaughtExceptionHandler","handled":false,"source":"cause"},
            "stacktrace":{"frames":[{"function":"read","module":"java.io.File","in_app":false,"platform":"native"}]}},
            {"type":"IllegalStateException","module":"java.lang","value":"outer","mechanism":{"type":"UncaughtExceptionHandler","handled":false},
            "stacktrace":{"frames":[
            {"function":"performCreate","module":"android.app.Activity","filename":"Activity.java","lineno":8305,"in_app":false},
            {"function":"onCreate","module":"app.damail.android.MainActivity","filename":"MainActivity.kt","lineno":21,"in_app":true}]}}]},
            "contexts":{"os":{"name":"Android","version":"13"},
            "device":{"name":"Phone 1","manufacturer":"Acme","model":"Phone 1","arch":"arm64-v8a"},
            "app":{"app_identifier":"app.damail.android","app_version":"0.1.0","app_build":"7","build_type":"release"}},
            "tags":{"kind":"jvm","build_type":"release","android_sdk":"33","locale":"zh-CN","thread":"main"}}
        """.trimIndent().replace("\n", "")
        assertEquals(expected, payload)
    }

    @Test
    fun `exceptions go oldest cause first and frames oldest call first`() {
        val event = SentryEnvelope.event(twoLevel, testConfig)
        val values = event.getValue("exception").jsonObject.getValue("values").jsonArray
        assertEquals(listOf("IOException", "IllegalStateException"), values.map { it.jsonObject.getValue("type").jsonPrimitive.content })
        val frames = values[1].jsonObject.getValue("stacktrace").jsonObject.getValue("frames").jsonArray
        assertEquals("onCreate", frames.last().jsonObject.getValue("function").jsonPrimitive.content)
    }

    @Test
    fun `anr and native reports carry kind, level, exit reason and trace`() {
        val anr = report(
            kind = CrashKind.Anr,
            type = "ApplicationNotResponding",
            message = "Input dispatching timed out",
            frames = emptyList(),
            trace = "\"main\" prio=5",
        )
            .copy(exit = "user request after error; importance=100")
        val event = SentryEnvelope.event(anr, testConfig)
        assertEquals("error", event.getValue("level").jsonPrimitive.content)
        assertEquals("anr", event.getValue("tags").jsonObject.getValue("kind").jsonPrimitive.content)
        val extra = event.getValue("extra").jsonObject
        assertEquals("\"main\" prio=5", extra.getValue("trace").jsonPrimitive.content)
        assertEquals("user request after error; importance=100", extra.getValue("exit").jsonPrimitive.content)
        val value = event.getValue("exception").jsonObject.getValue("values").jsonArray.single().jsonObject
        assertEquals("anr", value.getValue("mechanism").jsonObject.getValue("type").jsonPrimitive.content)
        assertFalse("no empty stacktrace", value.containsKey("stacktrace"))

        val native = SentryEnvelope.event(report(kind = CrashKind.Native, type = "SIGABRT"), testConfig)
        assertEquals("fatal", native.getValue("level").jsonPrimitive.content)
        assertEquals("native", native.getValue("tags").jsonObject.getValue("kind").jsonPrimitive.content)
        assertFalse(native.containsKey("extra"))
    }

    @Test
    fun `debug builds are marked as the debug environment`() {
        val event = SentryEnvelope.event(twoLevel, testConfig.copy(debug = true, versionName = "0.1.0-debug"))
        assertEquals("debug", event.getValue("environment").jsonPrimitive.content)
        assertEquals("app.damail.android@0.1.0-debug+7", event.getValue("release").jsonPrimitive.content)
    }

    @Test
    fun `nothing the event holds is wider than the report`() {
        // Guards the privacy claim: the event contains these top-level keys and no user, request or server_name.
        val keys = SentryEnvelope.event(twoLevel, testConfig).keys
        assertEquals(
            setOf("event_id", "timestamp", "platform", "level", "release", "dist", "environment", "sdk", "exception", "contexts", "tags"),
            keys,
        )
    }

    @Suppress("unused")
    private fun JsonObject.arrayOf(key: String): JsonArray = getValue(key).jsonArray
}

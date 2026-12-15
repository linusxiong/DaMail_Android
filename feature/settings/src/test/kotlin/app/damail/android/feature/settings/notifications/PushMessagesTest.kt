package app.damail.android.feature.settings.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PushMessagesTest {
    private fun route(json: String, decrypted: Boolean = true) = PushMessages.route(json.toByteArray(), decrypted)

    @Test
    fun `new mail events ask for the check and nothing else`() {
        assertEquals(
            PushAction.CheckMail,
            route("""{"event":"message.received","title":"Alice","body":"Hello","timestamp":"2026-12-15T00:00:00Z"}"""),
        )
        assertEquals(
            PushAction.CheckMail,
            route("""{"event":"message.important","title":"x","body":"y","url":"https://mail.example.com/t/1"}"""),
        )
    }

    private fun shown(title: String, body: String, event: String, timestamp: String = "") =
        PushAction.ShowEvent(title, body, PushMessages.eventId(event, timestamp, title, body))

    private fun idOf(json: String) = (route(json) as PushAction.ShowEvent).id

    @Test
    fun `other events are shown as they are`() {
        assertEquals(
            shown("DaMail", "Test notification", "test"),
            route("""{"event":"test","title":"DaMail","body":"Test notification"}"""),
        )
        assertEquals(
            shown("Code", "123456", "message.verification"),
            route("""{"event":"message.verification","title":"Code","body":"123456","data":{"codes":["123456"]},"copy":"123456"}"""),
        )
        val events =
            listOf("rule.matched", "draft.pending", "draft.approved", "followup.due", "account.error", "report.daily", "report.weekly")
        for (event in events) {
            assertEquals(shown("T", "B", event), route("""{"event":"$event","title":"T","body":"B"}"""))
        }
    }

    @Test
    fun `every event gets its own notification id, a repeated one the same`() {
        val a = """{"event":"test","title":"T","body":"B","timestamp":"2026-12-15T10:00:00Z"}"""
        assertEquals(idOf(a), idOf(a))
        assertTrue(idOf(a) >= 0)
        val others =
            listOf(
                """{"event":"test","title":"T","body":"B","timestamp":"2026-12-15T10:00:01Z"}""",
                """{"event":"rule.matched","title":"T","body":"B","timestamp":"2026-12-15T10:00:00Z"}""",
                """{"event":"test","title":"T2","body":"B","timestamp":"2026-12-15T10:00:00Z"}""",
                """{"event":"test","title":"T","body":"B2","timestamp":"2026-12-15T10:00:00Z"}""",
            )
        for (other in others) assertTrue("same id for $other", idOf(a) != idOf(other))
        // No process-wide counter: the same message maps to the same id after a restart too.
        assertEquals(PushMessages.eventId("test", "2026-12-15T10:00:00Z", "T", "B"), idOf(a))
    }

    @Test
    fun `a title or a body alone is enough, neither is not`() {
        assertEquals(shown("T", "", "test"), route("""{"event":"test","title":"T"}"""))
        assertEquals(shown("", "B", "test"), route("""{"event":"test","body":"B"}"""))
        assertEquals(PushAction.Ignore, route("""{"event":"test"}"""))
        assertEquals(PushAction.Ignore, route("""{"event":"test","title":"  ","body":"\n"}"""))
    }

    @Test
    fun `garbage is ignored`() {
        val junk =
            listOf(
                "", "not json", "[]", "42", "null", "\"message.received\"", "{",
                """{"event":5}""", """{"event":{"a":1}}""", """{"title":"x"}""",
            )
        for (text in junk) {
            assertEquals("for: $text", PushAction.Ignore, route(text))
        }
        assertEquals(PushAction.Ignore, PushMessages.route(ByteArray(0), true))
        assertEquals(PushAction.Ignore, PushMessages.route(byteArrayOf(0xC3.toByte(), 0x28, 0xFF.toByte()), true))
    }

    @Test
    fun `a message the connector could not decrypt is ignored even when it looks right`() {
        assertEquals(PushAction.Ignore, route("""{"event":"message.received"}""", decrypted = false))
    }

    @Test
    fun `an oversized message is ignored`() {
        val big = """{"event":"test","title":"T","body":"${"x".repeat(PushMessages.MAX_BYTES)}"}"""
        assertEquals(PushAction.Ignore, route(big))
    }

    @Test
    fun `control characters are stripped and long text is cut`() {
        val shown = route(
            """{"event":"test","title":"Hi\u0000\u0007 there","body":"line one\nline two\u001b[31m"}""",
        ) as PushAction.ShowEvent
        assertEquals("Hi there", shown.title)
        assertEquals("line one\nline two[31m", shown.body)

        val long = route("""{"event":"test","title":"${"t".repeat(500)}","body":"${"b".repeat(3000)}"}""") as PushAction.ShowEvent
        assertEquals(PushMessages.MAX_TITLE, long.title.length)
        assertTrue(long.title.endsWith("…"))
        assertEquals(PushMessages.MAX_BODY, long.body.length)
    }

    @Test
    fun `unknown fields and non-ASCII text are fine`() {
        assertEquals(
            shown("新邮件", "来自 Alice", "rule.matched"),
            route("""{"event":"rule.matched","title":"新邮件","body":"来自 Alice","future":{"a":[1,2]}}"""),
        )
    }
}

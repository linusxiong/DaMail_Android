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

    @Test
    fun `other events are shown as they are`() {
        assertEquals(
            PushAction.ShowEvent("DaMail", "Test notification"),
            route("""{"event":"test","title":"DaMail","body":"Test notification"}"""),
        )
        assertEquals(
            PushAction.ShowEvent("Code", "123456"),
            route("""{"event":"message.verification","title":"Code","body":"123456","data":{"codes":["123456"]},"copy":"123456"}"""),
        )
        for (event in listOf(
            "rule.matched",
            "draft.pending",
            "draft.approved",
            "followup.due",
            "account.error",
            "report.daily",
            "report.weekly",
        )) {
            assertEquals(PushAction.ShowEvent("T", "B"), route("""{"event":"$event","title":"T","body":"B"}"""))
        }
    }

    @Test
    fun `a title or a body alone is enough, neither is not`() {
        assertEquals(PushAction.ShowEvent("T", ""), route("""{"event":"test","title":"T"}"""))
        assertEquals(PushAction.ShowEvent("", "B"), route("""{"event":"test","body":"B"}"""))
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
            PushAction.ShowEvent("新邮件", "来自 Alice"),
            route("""{"event":"rule.matched","title":"新邮件","body":"来自 Alice","future":{"a":[1,2]}}"""),
        )
    }
}

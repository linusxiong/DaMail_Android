package app.damail.android.feature.assistant

import app.damail.android.core.model.AssistantConversation
import app.damail.android.core.model.AssistantMessage
import app.damail.android.core.model.AssistantRole
import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationExcerptTest {
    @Test
    fun `markdown syntax and citations are gone, the words stay`() {
        val answer =
            """
            ## Bills

            Found **4** mails, two are due soon [#12] [#7, #8].

            > Check the [help page](https://mail.example.com/help)

            - `renewal` on ~~the 19th~~ the 20th
            1. first
            """.trimIndent()
        assertEquals(
            "Bills Found 4 mails, two are due soon. Check the help page renewal on the 19th the 20th first",
            plainExcerpt(answer),
        )
    }

    @Test
    fun `a table is left out, or reads as its cells when there is nothing else`() {
        val table =
            """
            | Mail | Sender |
            |:---|---:|
            | Renewal [#1] | Acme |
            ---
            """.trimIndent()
        assertEquals("Mail Sender Renewal Acme", plainExcerpt(table))
        assertEquals("One is due. Pay it.", plainExcerpt("One is due.\n\n$table\n\nPay it."))
    }

    @Test
    fun `code blocks are skipped, also one that is never closed`() {
        assertEquals("Before After", plainExcerpt("Before\n```text\ncategory:finance\n```\nAfter"))
        assertEquals("Before", plainExcerpt("Before\n```\nhalf an answer"))
    }

    @Test
    fun `characters that only look like syntax stay`() {
        assertEquals("2 * 3 and snake_case, C# 8 and 5-10", plainExcerpt("2 * 3 and snake_case, C# 8 and 5-10"))
    }

    @Test
    fun `a long text is cut`() {
        assertEquals("aaaa…", plainExcerpt("aaaa bbbb", max = 5))
        assertEquals("aaaa", plainExcerpt("aaaa", max = 4))
    }

    @Test
    fun `the last message with text wins, so a failed answer falls back to its question`() {
        val conversation =
            AssistantConversation(
                1,
                messages = listOf(
                    AssistantMessage(AssistantRole.Assistant, "Older answer"),
                    AssistantMessage(AssistantRole.User, "What is due?"),
                    AssistantMessage(AssistantRole.Assistant, "", error = "Boom"),
                ),
            )
        assertEquals("What is due?", conversationExcerpt(conversation))
        assertEquals("", conversationExcerpt(AssistantConversation(2)))
    }
}

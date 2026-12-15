package app.damail.android.feature.assistant

import androidx.compose.ui.unit.dp
import app.damail.android.core.model.AssistantMessageRef
import app.damail.android.core.model.Sender
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.parseMarkdown
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerPiecesTest {
    @Test
    fun `thinking time is rounded to whole seconds and is never zero`() {
        assertEquals(1, thoughtSeconds(0))
        assertEquals(1, thoughtSeconds(400))
        assertEquals(1, thoughtSeconds(1_499))
        assertEquals(2, thoughtSeconds(1_500))
        assertEquals(12, thoughtSeconds(12_000))
        assertEquals(95, thoughtSeconds(94_600))
    }

    @Test
    fun `a heading gets room above it and sits close to what it introduces`() {
        val paragraph = MarkdownElementTypes.PARAGRAPH
        assertEquals(12.dp, blockGap(paragraph, MarkdownElementTypes.UNORDERED_LIST))
        assertEquals(12.dp, blockGap(MarkdownElementTypes.CODE_FENCE, paragraph))
        assertEquals(20.dp, blockGap(paragraph, MarkdownElementTypes.ATX_2))
        assertEquals(20.dp, blockGap(paragraph, MarkdownElementTypes.SETEXT_1))
        assertEquals(8.dp, blockGap(MarkdownElementTypes.ATX_2, paragraph))
        assertEquals(20.dp, blockGap(MarkdownElementTypes.ATX_1, MarkdownElementTypes.ATX_3))
    }

    @Test
    fun `the top level of a parsed answer has line end nodes between blocks, which the layout skips`() {
        val state = parseMarkdown("one\n\ntwo\n\n- item") as State.Success
        val types = state.node.children.map { it.type }
        assertEquals(2, types.count { it == MarkdownElementTypes.PARAGRAPH })
        assertEquals(1, types.count { it == MarkdownElementTypes.UNORDERED_LIST })
        // A blank line is two of them, and the library puts a gap before each node.
        assertEquals(4, types.count { it == MarkdownTokenTypes.EOL })
    }

    @Test
    fun `a source shows the sender and the date, whichever exist`() {
        val email = AssistantMessageRef(7, "t7", "Invoice", Sender("Billing", "billing@example.com"), "2026-03-02T10:00:00Z")
        assertEquals("Billing · Mar 2", sourceDetail(email) { "Mar 2" })
        assertEquals("billing@example.com · Mar 2", sourceDetail(email.copy(from = Sender(null, "billing@example.com"))) { "Mar 2" })
        assertEquals("billing@example.com · Mar 2", sourceDetail(email.copy(from = Sender(" ", "billing@example.com"))) { "Mar 2" })
        assertEquals("Billing", sourceDetail(email.copy(date = "")) { "" })
        assertEquals("", sourceDetail(email.copy(from = Sender(), date = "")) { "" })
    }
}

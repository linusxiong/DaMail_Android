package app.damail.android.feature.assistant

import org.intellij.markdown.ast.getTextInNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/** How an answer is cut into blocks, and which of them survive when it grows. */
class ParsedAnswerTest {
    private fun ParsedAnswer.texts() = blocks.map { it.node.getTextInNode(it.content).toString().trim() }

    private fun parse(text: String) = parseAnswer(text, streaming = true)

    @Test
    fun `a list is one block per item, everything else stays whole`() {
        val answer = parse("Two mails:\n\n- one\n- two\n  - nested\n\n> a quote\n> on two lines")
        assertEquals(listOf("Two mails:", "- one", "- two\n  - nested", "> a quote\n> on two lines"), answer.texts())
    }

    @Test
    fun `only the first item of a list has a gap above it`() {
        val gaps = parse("Mails:\n\n1. one\n2. two\n3. three\n\n## Next").blocks.map { it.gap.value }
        assertEquals(listOf(0f, 12f, 0f, 0f, 20f), gaps)
    }

    @Test
    fun `a numbered list whose numbers are not written in order stays whole`() {
        assertEquals(listOf("1. one\n1. two\n1. three"), parse("1. one\n1. two\n1. three").texts())
        assertEquals(listOf("4. one", "5. two"), parse("4. one\n5. two").texts())
    }

    @Test
    fun `a growing answer keeps the blocks that did not change`() {
        val first = parse("Intro\n\n- one\n- tw")
        val second = parse("Intro\n\n- one\n- two\n- three").reusing(first)
        assertSame(first.blocks[0], second.blocks[0])
        assertSame(first.blocks[1], second.blocks[1])
        assertNotSame(first.blocks[2], second.blocks[2])
        assertEquals(listOf("Intro", "- one", "- two", "- three"), second.texts())
    }

    @Test
    fun `a block with another text or another meaning is not kept`() {
        val first = parse("Same\n\nTotals\n\nEnd")
        assertNotSame(first.blocks[1], parse("Same\n\nTitles\n\nEnd").reusing(first).blocks[1])
        // The line below turns the paragraph into a heading.
        val heading = parse("Same\n\nTotals\n---").reusing(first)
        assertSame(first.blocks[0], heading.blocks[0])
        assertNotSame(first.blocks[1], heading.blocks[1])
    }

    @Test
    fun `a kept block does not hold on to its document`() {
        assertEquals(List(3) { null }, parse("Text\n\n- item\n\n---").blocks.map { it.node.parent })
    }
}

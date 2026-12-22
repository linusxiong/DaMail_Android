package app.damail.android.feature.assistant

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import app.damail.android.core.ui.theme.DamailTheme
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownParagraph
import kotlinx.coroutines.delay
import org.intellij.markdown.ast.getTextInNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** What an answer costs while it is being written: what is already there must not be drawn again. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class GrowingAnswerTest {
    @get:Rule val compose = createComposeRule()

    private val noLinks =
        object : UriHandler {
            override fun openUri(uri: String) = Unit
        }

    /** How often each paragraph was composed, by its text. */
    private val composed = mutableMapOf<String, Int>()
    private val counting =
        markdownComponents(
            table = { AssistantTable(it) },
            paragraph = { model ->
                val text = model.node.getTextInNode(model.content).toString()
                SideEffect { composed[text] = (composed[text] ?: 0) + 1 }
                MarkdownParagraph(model.content, model.node, style = model.typography.paragraph)
            },
        )

    private fun MarkdownStyle.counted() = MarkdownStyle(
        colors,
        typography,
        uriHandler,
        padding,
        dimens,
        annotator,
        counting,
    )

    private var text by mutableStateOf("")

    private fun waitFor(shown: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(shown, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    /** Writes the answer one of [versions] at a time, each on screen before the next. */
    private fun write(versions: List<String>, shown: (Int) -> String) {
        if (text.isEmpty()) {
            compose.setContent {
                DamailTheme(dynamicColor = false) {
                    Scaffold {
                        val style = rememberMarkdownStyle(noLinks)
                        AssistantMarkdown(text, streaming = true, style = remember(style) { style.counted() })
                    }
                }
            }
        }
        versions.forEachIndexed { index, version ->
            text = version
            waitFor(shown(index))
        }
        compose.waitForIdle()
    }

    @Test
    fun `finished paragraphs are not composed again while the answer grows`() {
        val parts = List(12) { "Paragraph number $it with **bold** words." }
        write(parts.indices.map { parts.take(it + 1).joinToString("\n\n") }) { "number $it with" }
        assertEquals(parts.associateWith { 1 }, composed)
    }

    @Test
    fun `finished list items are not composed again while the list grows`() {
        val items = List(12) { "Item number $it with [a link](https://example.com/$it)" }
        write(items.indices.map { last -> items.take(last + 1).joinToString("\n") { "- $it" } }) { "number $it with" }
        assertEquals(items.associateWith { 1 }, composed)
    }

    @Test
    fun `table cells already there are not laid out again while the table grows`() {
        val head = "| Email | From |\n|---|---|\n| Invoice for March [#7] | Billing |\n"
        write(listOf(head + "| Second row | Some")) { "Second row" }
        val before = layoutOf("Billing")
        write(listOf(head + "| Second row | Someone |\n| Third row | Nobody |")) { "Third row" }
        assertSame(before.layoutInput.text, layoutOf("Billing").layoutInput.text)
    }

    private fun layoutOf(cell: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        val action = compose.onNodeWithText(cell).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        assertTrue(action?.invoke(layouts) == true)
        return layouts.single()
    }

    @Test
    fun `a reference link gets its target when the definition arrives`() {
        write(listOf("Read [the guide] first.", "Read [the guide] first.\n\nThen reply.\n\n[the guide]: https://example.com/guide")) {
            listOf("Read", "Then reply")[it]
        }
        val links = compose.onNodeWithText("Read", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].single()
        val url = links.getLinkAnnotations(0, links.length).single().item as LinkAnnotation.Url
        assertEquals("https://example.com/guide", url.url)
    }

    @Test
    fun `an answer that grows faster than it is parsed still shows up while it grows`() {
        val shown = mutableListOf<Int>()
        compose.setContent {
            val links = remember { AnswerLinks() }
            val answer =
                rememberParsedAnswer(text, streaming = true, links) { text, streaming, _ ->
                    delay(3 * BATCH_MILLIS)
                    parseAnswer(text, streaming)
                }
            SideEffect { answer?.let { shown += it.blocks.size } }
        }
        compose.mainClock.autoAdvance = false
        for (paragraphs in 1..20) {
            text = List(paragraphs) { "Paragraph $it" }.joinToString("\n\n")
            compose.mainClock.advanceTimeBy(BATCH_MILLIS)
        }
        assertTrue("versions shown while the answer grew: $shown", shown.distinct().size >= 5)
        compose.mainClock.advanceTimeBy(10 * BATCH_MILLIS)
        assertEquals(20, shown.last())
    }

    private companion object {
        const val BATCH_MILLIS = 50L
    }
}

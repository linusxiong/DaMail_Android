package app.damail.android.feature.assistant

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** What an answer's markdown looks like on screen: citation markers, code blocks. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class AssistantMarkdownTest {
    @get:Rule val compose = createComposeRule()

    private val copied = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val noLinks =
        object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }

    private fun show(markdown: String, streaming: Boolean = false) {
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold {
                    CompositionLocalProvider(LocalUriHandler provides noLinks) {
                        AssistantMarkdown(markdown, streaming, rememberMarkdownStyle(noLinks), onCopy = { copied += it })
                    }
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Taps the middle of [target] inside the text of [node], the way a finger would. */
    private fun tapText(node: SemanticsNodeInteraction, target: String) {
        val results = mutableListOf<TextLayoutResult>()
        assertTrue(node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true)
        val layout = results.first()
        val start = layout.layoutInput.text.text.indexOf(target)
        val box = layout.getBoundingBox(start + target.length / 2)
        node.performTouchInput { click(box.center) }
    }

    @Test
    fun `a citation is a small number in the text, not the email id`() {
        show("Rent is due [#530] and water [#537], rent again [#530].")
        compose.onNodeWithText("Rent is due", substring = true)
            .assertTextEquals("Rent is due  1  and water  2 , rent again  1 .")
    }

    @Test
    fun `tapping a marker opens that email, tapping a web link does not`() {
        show("Rent is due [#530], see [the site](https://example.com/rent) and water [#537].")
        val text = compose.onNodeWithText("Rent is due", substring = true)
        tapText(text, "\u20092\u2009")
        tapText(text, "the site")
        tapText(text, "\u20091\u2009")
        assertEquals(listOf("${CITATION_SCHEME}537", "https://example.com/rent", "${CITATION_SCHEME}530"), opened)
    }

    @Test
    fun `a citation still being typed is not shown while streaming`() {
        show("Rent is due [#530] and water [#5", streaming = true)
        compose.onNodeWithText("Rent is due", substring = true).assertTextEquals("Rent is due  1  and water ")
    }

    @Test
    fun `a code block names its language and copies its code`() {
        show("Run this:\n\n```kotlin\nval answer = 42\nprintln(answer)\n```\n")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("kotlin")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("kotlin").assertIsDisplayed()
        compose.onNodeWithText("val answer = 42\nprintln(answer)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy").performClick()
        assertEquals(listOf("val answer = 42\nprintln(answer)"), copied)
    }

    @Test
    fun `a code block without a language still has its copy button`() {
        show("```\nls -la\n```")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("ls -la")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Copy").performClick()
        assertEquals(listOf("ls -la"), copied)
    }

    @Test
    fun `headings, lists, quotes and inline code all render their text`() {
        show(
            """
            # Title

            - first item
            - second item

            1. one
            2. two

            > quoted words

            Use `inline code` here.
            """.trimIndent(),
        )
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Title")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("first item").assertIsDisplayed()
        compose.onNodeWithText("two").assertIsDisplayed()
        compose.onNodeWithText("quoted words").assertIsDisplayed()
        compose.onNodeWithText("inline code", substring = true).assertIsDisplayed()
    }
}

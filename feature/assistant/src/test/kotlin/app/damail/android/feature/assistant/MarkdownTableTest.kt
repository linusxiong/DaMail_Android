package app.damail.android.feature.assistant

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.damail.android.core.ui.theme.DamailTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold

/** The markdown tables of an answer, as the assistant writes them: `subject [#id]` in the first column. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp-xxhdpi")
class MarkdownTableTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private val recorder =
        object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }

    private fun show(markdown: String) {
        compose.setContent {
            DamailTheme(dynamicColor = false) {
                Scaffold {
                    CompositionLocalProvider(LocalUriHandler provides recorder) {
                        AssistantMarkdown(markdown, streaming = false, style = rememberMarkdownStyle(recorder))
                    }
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Billing")).fetchSemanticsNodes().isNotEmpty() }
    }

    private val table =
        """
        | Email | From | Note |
        |---|---|---|
        | Acme Sound Beacon Premium annual subscription renews soon [#23] | Billing | Charged on the 20th, cancel any time from the account page |
        | Plain row without a mail | Someone | Nothing to open |
        """.trimIndent()

    @Test
    fun `every cell is shown in full, not clipped to one line`() {
        show(table)
        compose.onNodeWithText("Charged on the 20th, cancel any time from the account page").assertIsDisplayed()
        compose.onNodeWithText("Acme Sound Beacon Premium annual subscription renews soon", substring = true).assertIsDisplayed()
    }

    @Test
    fun `tapping any cell of a row that cites a mail opens that mail`() {
        show(table)
        compose.onNodeWithText("Billing").performClick()
        compose.onNodeWithText("Charged on the 20th, cancel any time from the account page").performClick()
        assertEquals(listOf("${CITATION_SCHEME}23", "${CITATION_SCHEME}23"), opened)
    }

    @Test
    fun `a row without a citation is not a tap target`() {
        show(table)
        compose.onNodeWithText("Someone").performClick()
        assertTrue(opened.isEmpty())
    }
}

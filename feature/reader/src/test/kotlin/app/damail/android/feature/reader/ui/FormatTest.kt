package app.damail.android.feature.reader.ui

import androidx.compose.ui.graphics.Color
import app.damail.android.core.model.Amount
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class FormatTest {
    @Test fun `sizes use binary units`() {
        assertEquals("0 B", formatSize(0, Locale.US))
        assertEquals("1023 B", formatSize(1023, Locale.US))
        assertEquals("1.5 KB", formatSize(1536, Locale.US))
        assertEquals("3.2 MB", formatSize(3_355_443, Locale.US))
    }

    @Test fun `snippets collapse whitespace and fall back to stripped html`() {
        assertEquals("Hello world", snippetOf("  Hello \n\n world ", "<p>ignored</p>"))
        assertEquals("Only html here", snippetOf(null, "<div><b>Only</b>  html <i>here</i></div>"))
        assertEquals("Only html here", snippetOf("   ", "<p>Only html here</p>"))
        assertEquals(10, snippetOf("x".repeat(500), null, max = 10).length)
        assertEquals("", snippetOf(null, null))
    }

    @Test fun `snippets look at the beginning only and take whatever comes`() {
        assertEquals("Late start", snippetOf("\n".repeat(20_000) + "Late start", null))
        assertEquals("a < b", snippetOf(null, "<p>a < b"))
        assertEquals("", snippetOf(null, "<p>" + " ".repeat(5_000) + "too far down</p>"))
        // Longer than the part looked at: an open tag there is not a tag any more, but nothing breaks.
        assertEquals("Hi", snippetOf(null, "Hi<br" + " ".repeat(10_000) + ">").removeSuffix("<br"))
        assertEquals(160, snippetOf("word ".repeat(100_000), null).length.coerceAtLeast(160))
    }

    @Test fun `amounts are formatted as currency`() {
        assertEquals("\$1,200.50", money(Amount(1200.5, "USD"), Locale.US))
        assertEquals("\$9.99", money(Amount(9.99, "usd", "Total"), Locale.US))
    }

    @Test fun `a currency code the model invented is shown as text`() {
        assertEquals("XX9 12.5", money(Amount(12.5, "XX9"), Locale.US))
    }

    @Test fun `label names follow the app language`() {
        val names = mapOf("zh-CN" to "账单", "en" to "Bills")
        assertEquals("账单", localizedName(names, "Bills*", Locale.SIMPLIFIED_CHINESE))
        assertEquals("Bills", localizedName(names, "x", Locale.US))
        assertEquals("fallback", localizedName(emptyMap(), "fallback", Locale.US))
        assertEquals("fallback", localizedName(mapOf("en" to " "), "fallback", Locale.US))
    }

    @Test fun `colors come from preset names or hex`() {
        val fallback = Color.Gray
        assertEquals(Color(0xFF1677FF), namedColor("blue", fallback))
        assertEquals(Color(0xFF1677FF), namedColor("BLUE", fallback))
        assertEquals(Color(0xFF123456), namedColor("#123456", fallback))
        assertEquals(Color(0x80123456), namedColor("#80123456", fallback))
        assertEquals(fallback, namedColor("#12", fallback))
        assertEquals(fallback, namedColor("nonsense", fallback))
        assertEquals(fallback, namedColor(null, fallback))
        assertEquals(fallback, namedColor("", fallback))
    }
}

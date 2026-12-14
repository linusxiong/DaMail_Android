package app.damail.android.feature.compose

/**
 * Small HTML/text conversions the composer needs around the rich editor. Ports of the web client's
 * `textToHtml`, `htmlToText` and `prettyHtml` (web/src/components/RichEditor.tsx, web/src/lib/htmlText.ts).
 */
internal object HtmlText {
    private val SCRIPTS =
        Regex("<(script|style|head|title)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LINKS =
        Regex("<a\\s[^>]*?href\\s*=\\s*([\"'])(.*?)\\1[^>]*>(.*?)</a\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val LIST_ITEM = Regex("<li\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val CELL_END = Regex("</t[dh]\\s*>", RegexOption.IGNORE_CASE)
    private val BLOCK =
        Regex("</?(p|div|h[1-6]|tr|table|blockquote|section|article|header|footer|ul|ol|pre)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val TAG = Regex("<[^>]*>")
    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
    private val LAYOUT_ONLY = Regex("<\\s*(table|img|style|svg|iframe|video|form|html|head|body|!doctype)\\b", RegexOption.IGNORE_CASE)
    private val PRETTY_CLOSE = Regex("(</(?:p|h[1-6]|li|ul|ol|blockquote|tr|table|thead|tbody|div)>)(?!\\n)", RegexOption.IGNORE_CASE)
    private val PRETTY_OPEN = Regex("(<(?:ul|ol|table|tbody|thead|tr)(?:\\s[^>]*)?>)(?!\\n)", RegexOption.IGNORE_CASE)

    /** Plain text to editor HTML: blank-line separated paragraphs, single newlines as `<br>`. */
    fun fromPlain(text: String): String {
        if (text.isEmpty()) return ""
        return text.split(Regex("\r?\n\r?\n")).joinToString("") { p -> "<p>${escape(p).replace(Regex("\r?\n"), "<br>")}</p>" }
    }

    /** Text part of a mail written as HTML source: tags dropped, blocks and list items on their own lines. */
    fun toPlain(html: String): String {
        var s = html.replace(Regex("\\s+"), " ")
        s = SCRIPTS.replace(s, "")
        s = LINKS.replace(s) { m ->
            val href = m.groupValues[2]
            val label = m.groupValues[3]
            if (href.startsWith("http", ignoreCase = true) && !label.contains(href)) "$label ($href)" else label
        }
        s = BREAK.replace(s, "\n")
        s = LIST_ITEM.replace(s, "\n• ")
        s = CELL_END.replace(s, "\t")
        s = BLOCK.replace(s, "\n")
        s = TAG.replace(s, "")
        s = decode(s)
        return s.split('\n').joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    /** Adds line breaks after block tags so source mode is readable. */
    fun pretty(html: String): String = PRETTY_OPEN.replace(PRETTY_CLOSE.replace(html, "$1\n"), "$1\n").trim()

    /**
     * True when the editor cannot represent [html] (tables, images, stylesheets, whole documents), so the
     * draft opens in source mode instead of silently losing structure (ADR 0010).
     */
    fun needsSourceView(html: String?): Boolean = !html.isNullOrBlank() && LAYOUT_ONLY.containsMatchIn(html)

    fun escape(s: String): String = buildString(s.length + 16) {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    private fun decode(s: String): String = ENTITY.replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") -> e.substring(2).toIntOrNull(16)?.let(::codePoint)
            e.startsWith("#") -> e.substring(1).toIntOrNull()?.let(::codePoint)
            else -> NAMED[e.lowercase()]
        } ?: m.value
    }

    private fun codePoint(cp: Int): String? = if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else null

    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "copy" to "©")
}

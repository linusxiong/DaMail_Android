package app.damail.android.feature.assistant

/**
 * The assistant cites emails inline as `[#123]` (the message id the tools return). The markdown view
 * turns them into links with this scheme so a tap can be told apart from a web link.
 */
internal const val CITATION_SCHEME = "damail-mail://"

private val CITATION = Regex("""\[#(\d+)]""")

// The model sometimes wraps a citation in a markdown link: [text [#12]](https://…).
private val CITATION_IN_LINK = Regex("""\[([^\]]*?)\s*\[#(\d+)]]\([^)]*\)""")

// A citation still being typed at the end of a streaming text: "[", "[#" or "[#12".
private val UNFINISHED_CITATION = Regex("""\[#?\d*$""")

/** Message ids cited in [text], in order of first appearance, without duplicates. */
internal fun citedMessageIds(text: String): List<Long> =
    CITATION.findAll(text).mapNotNull { it.groupValues[1].toLongOrNull() }.distinct().toList()

/**
 * Markdown for the view: `[#12]` becomes a link to [CITATION_SCHEME]. While [streaming], a half-typed
 * citation at the very end is hidden so it does not flash as raw text before turning into a link.
 */
internal fun withCitationLinks(text: String, streaming: Boolean = false): String {
    val body = if (streaming) text.replace(UNFINISHED_CITATION, "") else text
    return body
        .replace(CITATION_IN_LINK) { "${it.groupValues[1]} [#${it.groupValues[2]}]" }
        .replace(Regex("""\[#(\d+)](?!\()""")) { "[#${it.groupValues[1]}]($CITATION_SCHEME${it.groupValues[1]})" }
}

/** The message id of a link produced by [withCitationLinks], or null for any other link. */
internal fun citedMessageIdOf(uri: String): Long? = uri.removePrefix(CITATION_SCHEME).takeIf { it.length < uri.length }?.toLongOrNull()

private val CITATION_LINK = Regex(Regex.escape(CITATION_SCHEME) + """(\d+)""")

/** The first cited message id in markdown already run through [withCitationLinks] (a table row, say), or null. */
internal fun firstCitationLinkId(markdown: String): Long? = CITATION_LINK.find(markdown)?.groupValues?.get(1)?.toLongOrNull()

package app.damail.android.feature.assistant

/**
 * The assistant cites emails inline as `[#123]` (the message id the tools return). The markdown view
 * turns them into numbered markers (1, 2, 3 by order of first appearance) that link with this scheme,
 * so a tap can be told apart from a web link.
 */
internal const val CITATION_SCHEME = "damail-mail://"

private val CITATION = Regex("""\[#(\d+)]""")

// The model sometimes wraps a citation in a markdown link: [text [#12]](https://…).
private val CITATION_IN_LINK = Regex("""\[([^\]]*?)\s*\[#(\d+)]]\([^)]*\)""")

// A citation that is not already the text of a link.
private val UNLINKED_CITATION = Regex("""\[#(\d+)](?!\()""")

// A citation still being typed at the end of a streaming text: "[", "[#" or "[#12".
private val UNFINISHED_CITATION = Regex("""\[#?\d*$""")

// What [withCitationLinks] writes for one citation: the number as the link text, the message id as the target.
private val CITATION_MARKER = Regex("""\[(\d+)]\(${Regex.escape(CITATION_SCHEME)}(\d+)\)""")

/**
 * Message ids cited in [text], in order of first appearance, without duplicates. The position in this list
 * (plus one) is the number the answer shows for the email, inline and in the sources list.
 */
internal fun citedMessageIds(text: String): List<Long> =
    CITATION.findAll(text).mapNotNull { it.groupValues[1].toLongOrNull() }.distinct().toList()

/**
 * Markdown for the view: `[#12]` becomes `[n](damail-mail://12)`, n being the number of the email in this
 * answer. Numbers only depend on what came before, so they do not change while the answer grows. While
 * [streaming], a half-typed citation at the very end is hidden so it does not flash as raw text before
 * turning into a marker.
 */
internal fun withCitationLinks(text: String, streaming: Boolean = false): String {
    val body = if (streaming) text.replace(UNFINISHED_CITATION, "") else text
    val numbers = citedMessageIds(body).withIndex().associate { (index, id) -> id to index + 1 }
    return body
        .replace(CITATION_IN_LINK) { "${it.groupValues[1]} [#${it.groupValues[2]}]" }
        .replace(UNLINKED_CITATION) { match ->
            val id = match.groupValues[1]
            val number = id.toLongOrNull()?.let(numbers::get)
            if (number == null) match.value else "[$number]($CITATION_SCHEME$id)"
        }
}

/** The message id of a link produced by [withCitationLinks], or null for any other link. */
internal fun citedMessageIdOf(uri: String): Long? = uri.removePrefix(CITATION_SCHEME).takeIf { it.length < uri.length }?.toLongOrNull()

private val CITATION_LINK = Regex(Regex.escape(CITATION_SCHEME) + """(\d+)""")

/** The first cited message id in markdown already run through [withCitationLinks] (a table row, say), or null. */
internal fun firstCitationLinkId(markdown: String): Long? = CITATION_LINK.find(markdown)?.groupValues?.get(1)?.toLongOrNull()

/** One inline citation as the markdown view draws it: the [number] shown in the text, the email it opens. */
internal data class CitationMarker(val number: Int, val messageId: Long)

/** [markdown] is exactly one link written by [withCitationLinks] (`[2](damail-mail://12)`), or null for anything else. */
internal fun citationMarkerOf(markdown: String): CitationMarker? {
    val match = CITATION_MARKER.matchEntire(markdown) ?: return null
    val number = match.groupValues[1].toIntOrNull() ?: return null
    val id = match.groupValues[2].toLongOrNull() ?: return null
    return CitationMarker(number, id)
}

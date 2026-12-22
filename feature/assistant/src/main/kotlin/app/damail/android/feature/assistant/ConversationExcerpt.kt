package app.damail.android.feature.assistant

import app.damail.android.core.model.AssistantConversation

/** The second line of a conversation in the list: the start of its last message that has any text, as plain text. */
internal fun conversationExcerpt(conversation: AssistantConversation): String =
    conversation.messages.asReversed().firstNotNullOfOrNull { plainExcerpt(it.content).ifEmpty { null } }.orEmpty()

/**
 * The first [max] characters of a markdown text on one line, without its syntax: headings, list and quote markers,
 * emphasis, link targets and citations (`[#12]`). Code blocks are skipped, and tables too unless there is nothing else:
 * their cells make no sentence. Stops reading as soon as it has enough, so a very long answer costs no more than a
 * short one.
 */
internal fun plainExcerpt(markdown: String, max: Int = EXCERPT_LENGTH): String =
    excerpt(markdown, max, tables = false).ifEmpty { excerpt(markdown, max, tables = true) }

private fun excerpt(markdown: String, max: Int, tables: Boolean): String {
    val out = StringBuilder()
    var inCode = false
    for (line in markdown.lineSequence()) {
        if (FENCE.containsMatchIn(line)) {
            inCode = !inCode
            continue
        }
        if (inCode || RULE.matches(line) || (!tables && line.trimStart().startsWith('|'))) continue
        val text = plainLine(line)
        if (text.isEmpty()) continue
        if (out.isNotEmpty()) out.append(' ')
        out.append(text)
        if (out.length >= max) break
    }
    return if (out.length <= max) out.toString() else out.take(max).trimEnd().toString() + "…"
}

private fun plainLine(line: String): String = line
    .replace(LINE_MARKER, "")
    .replace(CITATION, "")
    .replace(LINK, "$1")
    .replace(EMPHASIS, "")
    .replace(SPACES, " ")
    .trim()

private const val EXCERPT_LENGTH = 160
private val FENCE = Regex("^\\s*(```|~~~)")

/** A thematic break, or the `|---|---|` row under a table's header. */
private val RULE = Regex("^[\\s|:*_-]*$")
private val LINE_MARKER = Regex("^\\s*(?:>\\s*)*(?:#{1,6}\\s+|[-*+]\\s+|\\d{1,3}[.)]\\s+)?")
private val CITATION = Regex("\\s*\\[#\\d+(?:\\s*,\\s*#\\d+)*]")
private val LINK = Regex("!?\\[([^\\]]*)]\\([^)]*\\)")

/** Markers of bold, italics, strikethrough and code; `2 * 3` and `a_b` stay as they are. */
private val EMPHASIS = Regex("\\*{1,3}(?=\\S)|(?<=\\S)\\*{1,3}|__|~~|`")
private val SPACES = Regex("[\\s|]+")
